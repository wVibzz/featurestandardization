package net.vibzz.featurestandardization;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import net.minecraft.util.math.ChunkPos;

public final class PrefetchPlanner {
    public static final class Plan {
        public final int[] ox;
        public final int[] oz;
        public final byte[] firstStep;
        public final int stepBudget;

        Plan(int[] ox, int[] oz, byte[] firstStep) {
            this.ox = ox;
            this.oz = oz;
            this.firstStep = firstStep;
            this.stepBudget = Math.max(1, (ox.length + 3) / 4);
        }
    }

    private static final Int2ObjectOpenHashMap<Plan> CACHE = new Int2ObjectOpenHashMap<>();

    public static int gray(int x, int z) {
        return ((z & 1) << 1) | ((x ^ z) & 1);
    }

    public static int rank(int x, int z) {
        return (gray(x >> 1, z >> 1) << 2) | gray(x, z);
    }

    public static synchronized Plan getPlan(int radius, int cx, int cz, int dx, int dz) {
        int mx = cx & 3;
        int mz = cz & 3;
        int key = (radius << 10) | (mx << 8) | (mz << 6) | ((dx + 1) << 3) | (dz + 1);
        Plan cached = CACHE.get(key);
        if (cached != null) return cached;
        Plan built = build(radius, mx, mz, dx, dz);
        CACHE.put(key, built);
        return built;
    }

    private static Plan build(int radius, int mx, int mz, int dx, int dz) {
        int span = radius + 1;
        LongOpenHashSet covered = closureBox(mx, mz, span);
        Long2ByteOpenHashMap added = new Long2ByteOpenHashMap();
        for (int step = 1; step <= 4; step++) {
            LongOpenHashSet next = closureBox(mx + step * dx, mz + step * dz, span);
            for (long k : next) {
                if (covered.add(k)) {
                    added.put(k, (byte) step);
                }
            }
        }
        int n = added.size();
        Integer[] order = new Integer[n];
        int[] ox = new int[n];
        int[] oz = new int[n];
        byte[] fs = new byte[n];
        int[] rk = new int[n];
        int i = 0;
        for (Long2ByteOpenHashMap.Entry e : added.long2ByteEntrySet()) {
            long k = e.getLongKey();
            int x = ChunkPos.getPackedX(k);
            int z = ChunkPos.getPackedZ(k);
            ox[i] = x - mx;
            oz[i] = z - mz;
            fs[i] = e.getByteValue();
            rk[i] = rank(x, z);
            order[i] = i;
            i++;
        }
        Arrays.sort(order, (a, b) -> {
            int c = Byte.compare(fs[a], fs[b]);
            if (c != 0) return c;
            c = Integer.compare(rk[a], rk[b]);
            if (c != 0) return c;
            c = Integer.compare(ox[a], ox[b]);
            return c != 0 ? c : Integer.compare(oz[a], oz[b]);
        });
        int[] sOx = new int[n];
        int[] sOz = new int[n];
        byte[] sFs = new byte[n];
        for (int j = 0; j < n; j++) {
            int idx = order[j];
            sOx[j] = ox[idx];
            sOz[j] = oz[idx];
            sFs[j] = fs[idx];
        }
        return new Plan(sOx, sOz, sFs);
    }

    private static LongOpenHashSet closureBox(int cx, int cz, int span) {
        int side = span * 2 + 1;
        LongOpenHashSet seen = new LongOpenHashSet(side * side * 2);
        LongArrayList stack = new LongArrayList(side * side * 2);
        for (int x = cx - span; x <= cx + span; x++) {
            for (int z = cz - span; z <= cz + span; z++) {
                long k = ChunkPos.toLong(x, z);
                if (seen.add(k)) stack.add(k);
            }
        }
        while (!stack.isEmpty()) {
            long k = stack.popLong();
            int x = ChunkPos.getPackedX(k);
            int z = ChunkPos.getPackedZ(k);
            int cell = gray(x, z);
            int block = gray(x >> 1, z >> 1);
            if ((cell | block) == 0) continue;
            if (cell != 0) {
                long d = ChunkPos.toLong(x + cell - 2, z + (cell & 1) - 1);
                if (seen.add(d)) stack.add(d);
            } else {
                int dz = block == 2 ? 2 : 0;
                int dx = 2 - dz;
                long d1 = ChunkPos.toLong(x - dx, z - dz + 1);
                long d2 = ChunkPos.toLong(x + dx, z + dz + 1);
                if (seen.add(d1)) stack.add(d1);
                if (seen.add(d2)) stack.add(d2);
            }
        }
        return seen;
    }
}
