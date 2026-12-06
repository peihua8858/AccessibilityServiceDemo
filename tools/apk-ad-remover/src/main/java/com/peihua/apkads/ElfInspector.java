package com.peihua.apkads;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal ELF reader: enough to map virtual addresses to file offsets and to
 * audit whether the LOAD segments satisfy the 16 KB page size requirement
 * (p_align, p_offset and p_vaddr must all be 16 KB aligned).
 */
final class ElfInspector {
    static final long PAGE_16K = 0x4000L;

    private ElfInspector() {
    }

    static final class Segment {
        final long offset;
        final long vaddr;
        final long filesz;
        final long memsz;
        final long align;
        final int flags;

        Segment(long offset, long vaddr, long filesz, long memsz, long align, int flags) {
            this.offset = offset;
            this.vaddr = vaddr;
            this.filesz = filesz;
            this.memsz = memsz;
            this.align = align;
            this.flags = flags;
        }

        boolean offsetAligned(long page) {
            return offset % page == 0;
        }

        boolean vaddrAligned(long page) {
            return vaddr % page == 0;
        }

        boolean congruent(long page) {
            return ((vaddr - offset) % page) == 0;
        }
    }

    static boolean isElf(byte[] data) {
        return data.length > 64 && data[0] == 0x7F && data[1] == 'E' && data[2] == 'L' && data[3] == 'F';
    }

    static List<Segment> loadSegments(byte[] data) {
        List<Segment> segments = new ArrayList<>();
        if (!isElf(data)) {
            return segments;
        }
        boolean is64 = data[4] == 2;
        ByteBuffer buffer = ByteBuffer.wrap(data).order(data[5] == 1 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        long phoff;
        int phentsize;
        int phnum;
        if (is64) {
            phoff = buffer.getLong(0x20);
            phentsize = buffer.getShort(0x36) & 0xFFFF;
            phnum = buffer.getShort(0x38) & 0xFFFF;
        } else {
            phoff = buffer.getInt(0x1C) & 0xFFFFFFFFL;
            phentsize = buffer.getShort(0x2A) & 0xFFFF;
            phnum = buffer.getShort(0x2C) & 0xFFFF;
        }
        for (int i = 0; i < phnum; i++) {
            int base = (int) (phoff + (long) i * phentsize);
            if (base < 0 || base + phentsize > data.length) {
                break;
            }
            int type;
            long offset;
            long vaddr;
            long filesz;
            long memsz;
            long align;
            int flags;
            if (is64) {
                type = buffer.getInt(base);
                flags = buffer.getInt(base + 4);
                offset = buffer.getLong(base + 8);
                vaddr = buffer.getLong(base + 16);
                filesz = buffer.getLong(base + 32);
                memsz = buffer.getLong(base + 40);
                align = buffer.getLong(base + 48);
            } else {
                type = buffer.getInt(base);
                offset = buffer.getInt(base + 4) & 0xFFFFFFFFL;
                vaddr = buffer.getInt(base + 8) & 0xFFFFFFFFL;
                filesz = buffer.getInt(base + 16) & 0xFFFFFFFFL;
                memsz = buffer.getInt(base + 20) & 0xFFFFFFFFL;
                flags = buffer.getInt(base + 24);
                align = buffer.getInt(base + 28) & 0xFFFFFFFFL;
            }
            if (type == 1) {
                segments.add(new Segment(offset, vaddr, filesz, memsz, align, flags));
            }
        }
        return segments;
    }

    /** Maps a virtual address to the file offset, or -1 when it is not backed by file data. */
    static long fileOffsetForVaddr(byte[] data, long vaddr) {
        for (Segment segment : loadSegments(data)) {
            if (vaddr >= segment.vaddr && vaddr < segment.vaddr + segment.filesz) {
                return segment.offset + (vaddr - segment.vaddr);
            }
        }
        return -1;
    }

    /** Returns null when the library already satisfies the 16 KB requirement, otherwise a short reason. */
    static String alignmentProblem(byte[] data) {
        if (!isElf(data)) {
            return "不是 ELF 文件";
        }
        List<Segment> segments = loadSegments(data);
        if (segments.isEmpty()) {
            return "没有 LOAD 段";
        }
        for (Segment segment : segments) {
            if (segment.align % PAGE_16K != 0) {
                return String.format("LOAD 段未对齐 (p_align=0x%x)", segment.align);
            }
            if (!segment.offsetAligned(PAGE_16K)) {
                return String.format("LOAD 段未对齐 (p_offset=0x%x)", segment.offset);
            }
            if (!segment.congruent(PAGE_16K)) {
                return String.format("LOAD 段未对齐 (p_vaddr=0x%x 与 p_offset 不同余)", segment.vaddr);
            }
        }
        return null;
    }
}
