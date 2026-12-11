package net.vibzz.featurestandardization.mixin;

import com.mojang.datafixers.DataFixer;
import com.mojang.datafixers.util.Either;
import net.vibzz.featurestandardization.ActivePlan;
import net.vibzz.featurestandardization.OrderEntry;
import net.vibzz.featurestandardization.PrefetchPlanner;
import net.vibzz.featurestandardization.WorkerPool;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import net.minecraft.server.WorldGenerationProgressListener;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.server.world.ThreadedAnvilChunkStorage;
import net.minecraft.structure.StructureManager;
import net.minecraft.structure.StructureStart;
import net.minecraft.util.math.BlockBox;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.registry.Registry;
import net.minecraft.util.thread.ThreadExecutor;
import net.minecraft.world.PersistentStateManager;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkProvider;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.gen.ChunkRandom;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.StructureConfig;
import net.minecraft.world.gen.feature.StructureFeature;
import net.minecraft.world.gen.surfacebuilder.SurfaceBuilder;
import net.minecraft.world.level.storage.LevelStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ThreadedAnvilChunkStorage.class)
public abstract class MixinThreadedAnvilChunkStorage implements WorkerPool.Holder {
    @Unique private static final ChunkTicketType<Long> ORDER = ChunkTicketType.create("feature_order", Long::compare);
    @Unique private static final int SLOT_FEATURES = 0;
    @Unique private static final int SLOT_LIQUID = 1;
    @Unique private static final int SLOT_STARTS = 2;
    @Unique private static final int MAX_SPEC_INFLIGHT = Integer.getInteger("featurestandardization.maxSpecInFlight", 64);
    @Unique private static final int MAX_BG_BACKLOG = Integer.getInteger("featurestandardization.maxBgBacklog", 64);
    @Unique private static final int ADMIT_PER_PASS = Integer.getInteger("featurestandardization.admitPerPass", 4);
    @Unique private static final long PLAN_IDLE_EXPIRE_NS = 2_000_000_000L;

    @Shadow @Final private ServerWorld world;
    @Shadow @Final private ChunkGenerator chunkGenerator;
    @Shadow @Final private ThreadExecutor<Runnable> mainThreadExecutor;
    @Shadow private volatile Long2ObjectLinkedOpenHashMap<ChunkHolder> chunkHolders;
    @Shadow protected abstract ChunkHolder getCurrentChunkHolder(long pos);
    @Shadow private boolean save(Chunk chunk) { throw new AssertionError(); }
    @Shadow private CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>> createChunkRegionFuture(ChunkPos center, int margin, IntFunction<ChunkStatus> statusFn) { throw new AssertionError(); }

    @Unique private final ChunkRandom portalRng = new ChunkRandom();
    @Unique @SuppressWarnings("unchecked")
    private final Long2ObjectOpenHashMap<OrderEntry>[] inFlight = new Long2ObjectOpenHashMap[] {
            new Long2ObjectOpenHashMap<OrderEntry>(),
            new Long2ObjectOpenHashMap<OrderEntry>(),
            new Long2ObjectOpenHashMap<OrderEntry>()
    };
    @Unique private final ConcurrentHashMap<Long, Integer> specSteps = new ConcurrentHashMap<>();
    @Unique private final ConcurrentHashMap<Long, Integer> terrainSpecSteps = new ConcurrentHashMap<>();
    @Unique private final ConcurrentLinkedQueue<OrderEntry> pendingRemovals = new ConcurrentLinkedQueue<>();
    @Unique private final AtomicBoolean drainScheduled = new AtomicBoolean();
    @Unique private final Map<Object, ActivePlan> plans = new HashMap<>();

    @Unique private WorkerPool workerPool;
    @Unique private StructureConfig portalConfig;
    @Unique private int dimId;
    @Unique private long ticketId;
    @Unique private int activeSpecRoots;
    @Unique private boolean closing;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void initPool(
            ServerWorld world, LevelStorage.Session session, DataFixer dataFixer, StructureManager structureManager,
            Executor workerExecutor, ThreadExecutor<Runnable> mainThreadExecutor, ChunkProvider chunkProvider,
            ChunkGenerator chunkGenerator, WorldGenerationProgressListener progressListener,
            Supplier<PersistentStateManager> persistentStateManagerFactory, int viewDistance, boolean sync, CallbackInfo ci
    ) {
        this.workerPool = WorkerPool.acquire(world.getServer());
        this.dimId = System.identityHashCode(world);
        this.portalConfig = chunkGenerator.getConfig().getStructureConfig(StructureFeature.RUINED_PORTAL);
        long seed = world.getSeed();
        for (SurfaceBuilder<?> sb : Registry.SURFACE_BUILDER) {
            synchronized (sb) { sb.initSeed(seed); }
        }
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void closePoolHead(CallbackInfo ci) {
        this.closing = true;
        this.plans.clear();
        for (int s = 0; s < inFlight.length; s++) {
            for (OrderEntry e : inFlight[s].values()) {
                e.future.complete(Either.right(ChunkHolder.Unloaded.INSTANCE));
                pendingRemovals.add(e);
            }
            inFlight[s].clear();
        }
        drainRemovals();
        this.specSteps.clear();
        this.terrainSpecSteps.clear();
    }

    @Inject(method = "close", at = @At("TAIL"))
    private void closePoolTail(CallbackInfo ci) {
        if (this.workerPool != null) {
            WorkerPool.release(world.getServer(), this.workerPool);
        }
    }

    @Override
    public WorkerPool featurestandardization$workerPool() {
        return this.workerPool;
    }

    @Override
    public int featurestandardization$speculativeStep(long posKey, boolean isFeatures) {
        Integer s = specSteps.get(posKey);
        if (s != null) return s;
        if (!isFeatures) {
            Integer ts = terrainSpecSteps.get(posKey);
            if (ts != null) return ts;
        }
        return 0;
    }

    @Override
    public void featurestandardization$onLiquidDone(long posKey) {
        terrainSpecSteps.remove(posKey);
    }

    @Override
    public void featurestandardization$planMove(Object sourceKey, int oldX, int oldZ, int newX, int newZ, int radius) {
        if (closing) return;
        int dx = newX - oldX, dz = newZ - oldZ;
        if (Math.max(Math.abs(dx), Math.abs(dz)) != 1) {
            plans.remove(sourceKey);
            return;
        }
        if (!specSteps.isEmpty() || !terrainSpecSteps.isEmpty()) {
            int span = radius + 1;
            LongOpenHashSet visited = new LongOpenHashSet(64);
            if (dx != 0) {
                int ex = newX + dx * span;
                for (int pz = newZ - span; pz <= newZ + span; pz++) promoteClosure(ex, pz, visited);
            }
            if (dz != 0) {
                int ez = newZ + dz * span;
                for (int px = newX - span; px <= newX + span; px++) promoteClosure(px, ez, visited);
            }
        }
        ActivePlan ap = plans.computeIfAbsent(sourceKey, k -> new ActivePlan());
        ap.baseX = newX;
        ap.baseZ = newZ;
        ap.plan = PrefetchPlanner.getPlan(radius, newX, newZ, dx, dz);
        ap.cursor = 0;
        ap.budget = ap.plan.stepBudget;
        ap.updatedNs = System.nanoTime();
    }

    @Override
    public void featurestandardization$clearPlan(Object sourceKey) {
        plans.remove(sourceKey);
    }

    @Override
    public void featurestandardization$pumpSpeculative(boolean idle) {
        if (!idle || closing || plans.isEmpty()) return;
        if (activeSpecRoots >= MAX_SPEC_INFLIGHT) return;
        if (workerPool.hasForegroundBacklog() || workerPool.bgBacklog() >= MAX_BG_BACKLOG) return;

        long now = System.nanoTime();
        Iterator<ActivePlan> it = plans.values().iterator();
        int admittedThisPass = 0;
        while (it.hasNext() && admittedThisPass < ADMIT_PER_PASS) {
            ActivePlan ap = it.next();
            if (now - ap.updatedNs > PLAN_IDLE_EXPIRE_NS) {
                it.remove();
                continue;
            }
            PrefetchPlanner.Plan plan = ap.plan;
            while (ap.budget > 0 && ap.cursor < plan.ox.length
                    && activeSpecRoots < MAX_SPEC_INFLIGHT
                    && workerPool.bgBacklog() < MAX_BG_BACKLOG
                    && admittedThisPass < ADMIT_PER_PASS) {
                int idx = ap.cursor++;
                int tx = ap.baseX + plan.ox[idx];
                int tz = ap.baseZ + plan.oz[idx];
                int step = plan.firstStep[idx];
                if (admitSpeculative(tx, tz, step)) {
                    ap.budget--;
                    admittedThisPass++;
                }
            }
            if (ap.cursor >= plan.ox.length) {
                it.remove();
            }
        }
    }

    @Unique
    private boolean admitSpeculative(int x, int z, int specStep) {
        long key = ChunkPos.toLong(x, z);
        if (inFlight[SLOT_FEATURES].containsKey(key)) {
            return false;
        }
        ChunkHolder cur = getCurrentChunkHolder(key);
        int level = 33 + ChunkStatus.getTargetGenerationRadius(ChunkStatus.FEATURES);
        if (cur != null && cur.getLevel() <= level && cur.getFuture(ChunkStatus.FEATURES).getNow(ChunkHolder.UNLOADED_CHUNK).left().isPresent()) {
            return false;
        }
        int liqLevel = 33 + ChunkStatus.getTargetGenerationRadius(ChunkStatus.LIQUID_CARVERS);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                long nk = ChunkPos.toLong(x + dx, z + dz);
                if (nk == key) {
                    specSteps.putIfAbsent(nk, specStep);
                } else {
                    ChunkHolder nh = getCurrentChunkHolder(nk);
                    if (nh == null || nh.getLevel() > liqLevel) {
                        terrainSpecSteps.putIfAbsent(nk, specStep);
                    }
                }
            }
        }
        CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> f = await(x, z, ChunkStatus.FEATURES, false, specStep, true);
        if (f == null) {
            specSteps.remove(key);
            return false;
        }
        return true;
    }

    @Unique
    private void promoteClosure(int x, int z, LongOpenHashSet visited) {
        long key = ChunkPos.toLong(x, z);
        if (!visited.add(key)) return;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                promoteSingle(ChunkPos.toLong(x + dx, z + dz));
            }
        }
        int cell = PrefetchPlanner.gray(x, z);
        int block = PrefetchPlanner.gray(x >> 1, z >> 1);
        if ((cell | block) == 0) return;
        if (cell != 0) {
            promoteClosure(x + cell - 2, z + (cell & 1) - 1, visited);
        } else {
            int dz = block == 2 ? 2 : 0;
            int dx = 2 - dz;
            promoteClosure(x - dx, z - dz + 1, visited);
            promoteClosure(x + dx, z + dz + 1, visited);
        }
    }

    @Unique
    private void promoteSingle(long key) {
        Integer prev = specSteps.remove(key);
        Integer tPrev = terrainSpecSteps.remove(key);
        OrderEntry fe = inFlight[SLOT_FEATURES].get(key);
        boolean hadSpec = prev != null || tPrev != null;
        if (fe != null && !fe.fgDemand) {
            fe.fgDemand = true;
            hadSpec = true;
        }
        if (hadSpec) workerPool.promote(dimId, key);
    }

    @Unique
    private void promoteWithAncestors(int x, int z) {
        if (specSteps.isEmpty() && terrainSpecSteps.isEmpty()) return;
        promoteClosure(x, z, new LongOpenHashSet(16));
    }

    @Redirect(
            method = "generateChunk",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/world/ThreadedAnvilChunkStorage;createChunkRegionFuture(Lnet/minecraft/util/math/ChunkPos;ILjava/util/function/IntFunction;)Ljava/util/concurrent/CompletableFuture;")
    )
    private CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>> overlapOrder(
            ThreadedAnvilChunkStorage self, ChunkPos pos, int margin, IntFunction<ChunkStatus> statusFn, ChunkHolder holder, ChunkStatus status
    ) {
        CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>> region = createChunkRegionFuture(pos, margin, statusFn);
        if (status == ChunkStatus.LIGHT) {
            return guardLightPortals(region, pos, holder);
        }
        if (status != ChunkStatus.FEATURES) return region;

        int x = pos.x, z = pos.z;
        int mySpec = featurestandardization$speculativeStep(pos.toLong(), true);
        boolean fg = mySpec == 0;
        int cell = PrefetchPlanner.gray(x, z), block = PrefetchPlanner.gray(x >> 1, z >> 1);
        CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> deps = null;
        if ((cell | block) != 0) {
            CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> a, b = null;
            if (cell != 0) {
                a = await(x + cell - 2, z + (cell & 1) - 1, ChunkStatus.FEATURES, fg, mySpec, false);
            } else {
                int dz = block == 2 ? 2 : 0, dx = 2 - dz;
                a = await(x - dx, z - dz + 1, ChunkStatus.FEATURES, fg, mySpec, false);
                b = await(x + dx, z + dz + 1, ChunkStatus.FEATURES, fg, mySpec, false);
            }
            deps = a == null ? b : b == null ? a : a.thenCombine(b, (l, r) -> l.left().isPresent() ? r : l);
        }

        CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>> regionWithPortals =
                portalConfig == null ? region : guardFeaturePortals(region, pos, margin, holder, fg, mySpec);

        return deps == null ? regionWithPortals : combine(regionWithPortals, deps, holder, ChunkStatus.FEATURES);
    }

    @Unique
    private CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>> guardFeaturePortals(
            CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>> region,
            ChunkPos pos, int margin, ChunkHolder holder, boolean fg, int specStep
    ) {
        int x = pos.x, z = pos.z;
        return region.thenCompose(either -> {
            if (!either.left().isPresent()) return CompletableFuture.completedFuture(either);
            List<Chunk> chunks = either.left().get();
            int side = margin * 2 + 1;
            LongOpenHashSet portalRefs = null;
            for (int dz = -4; dz <= 4; dz++) {
                for (int dx = -4; dx <= 4; dx++) {
                    StructureStart<?> start = chunks.get((dz + margin) * side + (dx + margin)).getStructureStart(StructureFeature.RUINED_PORTAL);
                    if (start != null && start.hasChildren()) {
                        if (portalRefs == null) portalRefs = new LongOpenHashSet();
                        addBoxChunks(portalRefs, start.getBoundingBox());
                    }
                }
            }
            if (portalRefs == null) return CompletableFuture.completedFuture(either);

            boolean selfRef = portalRefs.contains(ChunkPos.toLong(x, z));
            List<ChunkPos> featTargets = null;
            int myRank = PrefetchPlanner.rank(x, z);
            for (int dz = -3; dz <= 3; dz++) {
                for (int dx = -3; dx <= 3; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != 3) continue;
                    int nx = x + dx, nz = z + dz;
                    if ((selfRef || portalRefs.contains(ChunkPos.toLong(nx, nz))) && PrefetchPlanner.rank(nx, nz) < myRank) {
                        if (featTargets == null) featTargets = new ArrayList<>(4);
                        featTargets.add(new ChunkPos(nx, nz));
                    }
                }
            }
            if (!selfRef && featTargets == null) return CompletableFuture.completedFuture(either);

            List<ChunkPos> fTargets = featTargets;
            return CompletableFuture.completedFuture(null).thenComposeAsync(v -> {
                int curSpec = featurestandardization$speculativeStep(pos.toLong(), true);
                boolean curFg = curSpec == 0;
                List<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> waits = null;
                if (selfRef) {
                    for (int dz = -2; dz <= 2; dz++) {
                        for (int dx = -2; dx <= 2; dx++) {
                            if (Math.max(Math.abs(dx), Math.abs(dz)) == 2) {
                                waits = addWait(waits, await(x + dx, z + dz, ChunkStatus.LIQUID_CARVERS, curFg, curSpec, false));
                            }
                        }
                    }
                }
                if (fTargets != null) {
                    for (ChunkPos tp : fTargets) waits = addWait(waits, await(tp.x, tp.z, ChunkStatus.FEATURES, curFg, curSpec, false));
                }
                return waits == null ? CompletableFuture.completedFuture(either)
                        : combine(CompletableFuture.completedFuture(either), allDone(waits), holder, ChunkStatus.FEATURES);
            }, mainThreadExecutor);
        });
    }

    @Unique
    private CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>> guardLightPortals(
            CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>> region, ChunkPos pos, ChunkHolder holder
    ) {
        if (portalConfig == null) return region;
        int sp = portalConfig.getSpacing();
        int rMinX = Math.floorDiv(pos.x - 3, sp), rMaxX = Math.floorDiv(pos.x + 3, sp);
        int rMinZ = Math.floorDiv(pos.z - 3, sp), rMaxZ = Math.floorDiv(pos.z + 3, sp);
        List<ChunkPos> candidates = null;
        long seed = world.getSeed();
        for (int rx = rMinX; rx <= rMaxX; rx++) {
            for (int rz = rMinZ; rz <= rMaxZ; rz++) {
                ChunkPos cand = StructureFeature.RUINED_PORTAL.getStartChunk(portalConfig, seed, portalRng, rx * sp, rz * sp);
                if (Math.max(Math.abs(cand.x - pos.x), Math.abs(cand.z - pos.z)) <= 3) {
                    if (candidates == null) candidates = new ArrayList<>(2);
                    candidates.add(cand);
                }
            }
        }
        if (candidates == null) return region;

        List<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> startWaits = new ArrayList<>(candidates.size());
        for (ChunkPos cand : candidates) {
            CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> w = await(cand.x, cand.z, ChunkStatus.STRUCTURE_STARTS, true, 0, false);
            if (w != null) {
                startWaits.add(w);
            } else {
                ChunkHolder ch = getCurrentChunkHolder(cand.toLong());
                if (ch != null) startWaits.add(ch.getFuture(ChunkStatus.STRUCTURE_STARTS));
            }
        }
        if (startWaits.isEmpty()) return region;

        return CompletableFuture.allOf(startWaits.toArray(new CompletableFuture<?>[0])).thenComposeAsync(v -> {
            if (!ChunkHolder.getTargetGenerationStatus(holder.getLevel()).isAtLeast(ChunkStatus.LIGHT)) {
                return CompletableFuture.completedFuture(Either.right(ChunkHolder.Unloaded.INSTANCE));
            }
            LongOpenHashSet refs = null;
            for (CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> sw : startWaits) {
                Chunk c = sw.join().left().orElse(null);
                if (c == null) continue;
                StructureStart<?> start = c.getStructureStart(StructureFeature.RUINED_PORTAL);
                if (start != null && start.hasChildren()) {
                    if (refs == null) refs = new LongOpenHashSet();
                    addBoxChunks(refs, start.getBoundingBox());
                }
            }
            if (refs == null) return region;
            List<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> waits = null;
            for (int dz = -2; dz <= 2; dz++) {
                for (int dx = -2; dx <= 2; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) == 2 && refs.contains(ChunkPos.toLong(pos.x + dx, pos.z + dz))) {
                        waits = addWait(waits, await(pos.x + dx, pos.z + dz, ChunkStatus.FEATURES, true, 0, false));
                    }
                }
            }
            return waits == null ? region : combine(region, allDone(waits), holder, ChunkStatus.LIGHT);
        }, mainThreadExecutor);
    }

    @Unique
    private static void addBoxChunks(LongOpenHashSet set, BlockBox box) {
        int x0 = box.minX >> 4, x1 = box.maxX >> 4, z0 = box.minZ >> 4, z1 = box.maxZ >> 4;
        for (int cx = x0; cx <= x1; cx++) {
            for (int cz = z0; cz <= z1; cz++) set.add(ChunkPos.toLong(cx, cz));
        }
    }

    @Unique
    private static List<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> addWait(
            List<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> list,
            CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> f
    ) {
        if (f == null) return list;
        if (list == null) list = new ArrayList<>(4);
        list.add(f);
        return list;
    }

    @Unique
    private static CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> allDone(List<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> list) {
        CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> acc = list.get(0);
        for (int i = 1; i < list.size(); i++) {
            acc = acc.thenCombine(list.get(i), (l, r) -> l.left().isPresent() ? r : l);
        }
        return acc;
    }

    @Unique
    private static CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>> combine(
            CompletableFuture<Either<List<Chunk>, ChunkHolder.Unloaded>> region,
            CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> dep,
            ChunkHolder holder,
            ChunkStatus status
    ) {
        return region.thenCombine(dep, (reg, d) -> {
            if (!reg.left().isPresent()) return reg;
            if (!d.left().isPresent()) return Either.right(d.right().get());
            if (!ChunkHolder.getTargetGenerationStatus(holder.getLevel()).isAtLeast(status)) return Either.right(ChunkHolder.Unloaded.INSTANCE);
            return reg;
        });
    }

    @Unique
    private static int slotFor(ChunkStatus target) {
        if (target == ChunkStatus.FEATURES) return SLOT_FEATURES;
        if (target == ChunkStatus.LIQUID_CARVERS) return SLOT_LIQUID;
        return SLOT_STARTS;
    }

    @Unique
    private CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> await(
            int x, int z, ChunkStatus target, boolean foreground, int specStep, boolean specRoot
    ) {
        if (closing) return ChunkHolder.UNLOADED_CHUNK_FUTURE;
        int slot = slotFor(target);
        long key = ChunkPos.toLong(x, z);

        OrderEntry existing = inFlight[slot].get(key);
        if (existing != null) {
            if (foreground && !existing.fgDemand) {
                existing.fgDemand = true;
                promoteWithAncestors(x, z);
            }
            return existing.future;
        }

        int radius = -ChunkStatus.getTargetGenerationRadius(target);
        int level = 33 - radius;
        ChunkHolder cur = getCurrentChunkHolder(key);
        if (cur != null && cur.getLevel() <= level && cur.getFuture(target).getNow(ChunkHolder.UNLOADED_CHUNK).left().isPresent()) {
            return null;
        }

        if (foreground) {
            promoteWithAncestors(x, z);
        } else if (specStep > 0) {
            specSteps.merge(key, specStep, Math::min);
        }

        ChunkPos pos = new ChunkPos(x, z);
        long id = ++ticketId;
        OrderEntry entry = new OrderEntry(slot, key, pos, radius, id, foreground, specRoot);
        inFlight[slot].put(key, entry);
        if (specRoot) activeSpecRoots++;

        world.getChunkManager().addTicket(ORDER, pos, radius, id);

        ThreadedAnvilChunkStorage self = (ThreadedAnvilChunkStorage) (Object) this;
        ChunkHolder nowCur = getCurrentChunkHolder(key);
        if (nowCur != null && nowCur.getLevel() <= level) {
            bridgeFuture(entry, nowCur.createFuture(target, self));
        } else {
            mainThreadExecutor.send(() -> {
                if (closing || entry.future.isDone()) return;
                ChunkHolder h = getCurrentChunkHolder(key);
                if (h == null || h.getLevel() > level) {
                    settleEntry(entry, Either.right(ChunkHolder.Unloaded.INSTANCE), null);
                } else {
                    bridgeFuture(entry, h.createFuture(target, self));
                }
            });
        }
        return entry.future;
    }

    @Unique
    private void bridgeFuture(OrderEntry entry, CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> src) {
        src.whenComplete((r, ex) -> settleEntry(entry, r, ex));
    }

    @Unique
    private void settleEntry(OrderEntry entry, Either<Chunk, ChunkHolder.Unloaded> result, Throwable ex) {
        if (ex != null) {
            entry.future.completeExceptionally(ex);
        } else {
            entry.future.complete(result);
        }
        pendingRemovals.add(entry);
        if (drainScheduled.compareAndSet(false, true)) {
            mainThreadExecutor.send(this::drainRemovals);
        }
    }

    @Unique
    private void drainRemovals() {
        drainScheduled.set(false);
        OrderEntry e;
        while ((e = pendingRemovals.poll()) != null) {
            if (e.removed) continue;
            e.removed = true;
            world.getChunkManager().removeTicket(ORDER, e.pos, e.radius, e.ticketId);
            if (e.specRoot) activeSpecRoots = Math.max(0, activeSpecRoots - 1);
            if (e.slot == SLOT_FEATURES) specSteps.remove(e.posKey);
            if (inFlight[e.slot].get(e.posKey) == e) {
                inFlight[e.slot].remove(e.posKey);
            }
        }
        if (!pendingRemovals.isEmpty() && drainScheduled.compareAndSet(false, true)) {
            mainThreadExecutor.send(this::drainRemovals);
        }
    }

    @Inject(method = "save(Z)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/world/ThreadedAnvilChunkStorage;unloadChunks(Ljava/util/function/BooleanSupplier;)V"))
    private void saveProtoChunks(boolean flush, CallbackInfo ci) {
        for (ChunkHolder holder : chunkHolders.values()) {
            CompletableFuture<Chunk> f;
            do {
                f = holder.getFuture();
                mainThreadExecutor.runTasks(f::isDone);
            } while (f != holder.getFuture());
            Chunk chunk = f.join();
            if (chunk instanceof ProtoChunk && chunk.getStatus().isAtLeast(ChunkStatus.LIQUID_CARVERS)) save(chunk);
        }
    }
}
