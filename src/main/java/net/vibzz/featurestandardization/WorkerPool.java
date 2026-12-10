package net.vibzz.featurestandardization;

import com.mojang.datafixers.util.Either;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ChunkHolder;
import net.minecraft.world.chunk.Chunk;

public final class WorkerPool {
    public interface Holder {
        WorkerPool featurestandardization$workerPool();
        int featurestandardization$speculativeStep(long posKey, boolean isFeatures);
        void featurestandardization$onLiquidDone(long posKey);
        void featurestandardization$planMove(Object sourceKey, int oldX, int oldZ, int newX, int newZ, int radius);
        void featurestandardization$clearPlan(Object sourceKey);
        void featurestandardization$pumpSpeculative(boolean idle);
    }

    public static final ReentrantLock STRUCTURES = new ReentrantLock();
    public static final ThreadLocal<Boolean> IN_POOL = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private static final AtomicInteger NEXT_ID = new AtomicInteger();
    private static final AtomicLong NEXT_SEQ = new AtomicLong();
    private static final Map<MinecraftServer, Entry> POOLS = new IdentityHashMap<>();

    private static final class Entry {
        final WorkerPool pool;
        int refs;
        Entry(WorkerPool pool) { this.pool = pool; this.refs = 1; }
    }

    public static WorkerPool acquire(MinecraftServer server) {
        synchronized (POOLS) {
            Entry e = POOLS.get(server);
            if (e == null) {
                e = new Entry(new WorkerPool(threadsFor(server)));
                POOLS.put(server, e);
            } else {
                e.refs++;
            }
            return e.pool;
        }
    }

    private static int threadsFor(MinecraftServer server) {
        int cpus = Runtime.getRuntime().availableProcessors();
        return Integer.getInteger("featurestandardization.threads", Math.max(2, cpus - (server.isDedicated() ? 2 : 4)));
    }

    public static void release(MinecraftServer server, WorkerPool pool) {
        boolean close = false;
        synchronized (POOLS) {
            Entry e = POOLS.get(server);
            if (e != null && e.pool == pool) {
                if (--e.refs <= 0) {
                    POOLS.remove(server);
                    close = true;
                }
            }
        }
        if (close) pool.shutdown();
    }

    private static final class Task implements Comparable<Task> {
        final int dimId;
        final long posKey;
        final long seq;
        int steps;
        boolean bg;
        boolean queued;
        final Supplier<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> supplier;
        final CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> out = new CompletableFuture<>();

        Task(int dimId, long posKey, int specStep,
             Supplier<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> supplier) {
            this.dimId = dimId;
            this.posKey = posKey;
            this.bg = specStep > 0;
            this.steps = specStep;
            this.seq = NEXT_SEQ.incrementAndGet();
            this.supplier = supplier;
        }

        @Override
        public int compareTo(Task o) {
            int c = Integer.compare(this.steps, o.steps);
            return c != 0 ? c : Long.compare(this.seq, o.seq);
        }
    }

    private final ReentrantLock lock = new ReentrantLock();
    private final Condition notEmpty = lock.newCondition();
    private final ArrayDeque<Task> fgQueue = new ArrayDeque<>();
    private final PriorityQueue<Task> bgQueue = new PriorityQueue<>();
    private final Map<Long, List<Task>> bgByKey = new HashMap<>();
    private final Thread[] workers;
    private final int bgLimit;
    private int bgRunning;
    private boolean closed;

    private WorkerPool(int threads) {
        this.bgLimit = Math.max(1, threads - 2);
        this.workers = new Thread[threads];
        for (int i = 0; i < threads; i++) {
            Thread t = new Thread(this::workerLoop, "featurestandardization-worker-" + NEXT_ID.incrementAndGet());
            t.setDaemon(true);
            t.start();
            this.workers[i] = t;
        }
    }

    private static long taskKey(int dimId, long posKey) {
        return posKey ^ ((long) dimId * 0x9E3779B97F4A7C15L);
    }

    public CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> submit(
            int dimId, long posKey, int specStep,
            Supplier<CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>>> supplier
    ) {
        Task task = new Task(dimId, posKey, specStep, supplier);
        lock.lock();
        try {
            if (closed) {
                task.out.complete(Either.right(ChunkHolder.Unloaded.INSTANCE));
                return task.out;
            }
            task.queued = true;
            if (task.bg) {
                bgQueue.add(task);
                bgByKey.computeIfAbsent(taskKey(dimId, posKey), k -> new ArrayList<>(2)).add(task);
            } else {
                fgQueue.addLast(task);
            }
            notEmpty.signal();
        } finally {
            lock.unlock();
        }
        return task.out;
    }

    public void promote(int dimId, long posKey) {
        long k = taskKey(dimId, posKey);
        lock.lock();
        try {
            List<Task> list = bgByKey.remove(k);
            if (list == null) return;
            boolean moved = false;
            for (int i = 0; i < list.size(); i++) {
                Task t = list.get(i);
                if (t.queued && t.bg && bgQueue.remove(t)) {
                    t.bg = false;
                    t.steps = 0;
                    fgQueue.addLast(t);
                    moved = true;
                }
            }
            if (moved) notEmpty.signalAll();
        } finally {
            lock.unlock();
        }
    }

    public boolean hasForegroundBacklog() {
        lock.lock();
        try {
            return !fgQueue.isEmpty();
        } finally {
            lock.unlock();
        }
    }

    public int bgBacklog() {
        lock.lock();
        try {
            return bgQueue.size() + bgRunning;
        } finally {
            lock.unlock();
        }
    }

    private void workerLoop() {
        while (true) {
            Task task;
            boolean ranBg;
            lock.lock();
            try {
                while (true) {
                    if (!fgQueue.isEmpty()) {
                        task = fgQueue.pollFirst();
                        task.queued = false;
                        ranBg = false;
                        break;
                    }
                    if (!bgQueue.isEmpty() && bgRunning < bgLimit) {
                        task = bgQueue.poll();
                        task.queued = false;
                        removeBgIndex(task);
                        bgRunning++;
                        ranBg = true;
                        break;
                    }
                    if (closed) return;
                    try {
                        notEmpty.await();
                    } catch (InterruptedException ignored) {
                    }
                }
            } finally {
                lock.unlock();
            }

            CompletableFuture<Either<Chunk, ChunkHolder.Unloaded>> inner = null;
            Throwable failure = null;
            IN_POOL.set(Boolean.TRUE);
            try {
                inner = task.supplier.get();
            } catch (Throwable t) {
                failure = t;
            } finally {
                IN_POOL.set(Boolean.FALSE);
            }

            if (ranBg) {
                lock.lock();
                try {
                    bgRunning--;
                    if (!bgQueue.isEmpty() && bgRunning < bgLimit) notEmpty.signal();
                } finally {
                    lock.unlock();
                }
            }

            if (failure != null) {
                task.out.completeExceptionally(failure);
            } else {
                inner.whenComplete((r, e) -> {
                    if (e != null) task.out.completeExceptionally(e);
                    else task.out.complete(r);
                });
            }
        }
    }

    private void removeBgIndex(Task task) {
        long k = taskKey(task.dimId, task.posKey);
        List<Task> list = bgByKey.get(k);
        if (list == null) return;
        list.remove(task);
        if (list.isEmpty()) bgByKey.remove(k);
    }

    public void shutdown() {
        List<Task> dropped = new ArrayList<>();
        lock.lock();
        try {
            if (closed) return;
            closed = true;
            while (!fgQueue.isEmpty()) dropped.add(fgQueue.pollFirst());
            while (!bgQueue.isEmpty()) dropped.add(bgQueue.poll());
            bgByKey.clear();
            notEmpty.signalAll();
        } finally {
            lock.unlock();
        }
        for (Task t : dropped) {
            t.out.complete(Either.right(ChunkHolder.Unloaded.INSTANCE));
        }
    }
}
