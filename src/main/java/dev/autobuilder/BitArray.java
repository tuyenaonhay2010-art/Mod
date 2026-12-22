package dev.autobuilder;

/** Mảng bit dồn sát của Litematica (giá trị được phép nằm vắt qua hai long). */
public final class BitArray {
    public static int bitsFor(int paletteSize) {
        return Math.max(2, 32 - Integer.numberOfLeadingZeros(paletteSize - 1));
    }
    public static int get(long[] data, int bits, long index) {
        long bit = index * bits;
        int word = (int) (bit >>> 6), off = (int) (bit & 63);
        long v = data[word] >>> off;
        if (off + bits > 64) v |= data[word + 1] << (64 - off);
        return (int) (v & ((1L << bits) - 1));
    }
}
