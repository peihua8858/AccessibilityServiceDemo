package com.peihua.apkads;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * Patches the binary AndroidManifest.xml inside an APK.
 *
 * <p>Only the attributes that are stored as plain integers in the attribute
 * stream are touched, so no resource table rebuild is required.
 */
final class AndroidManifestPatch {
    private static final int RES_XML_TYPE = 0x0003;
    private static final int RES_STRING_POOL_TYPE = 0x0001;
    private static final int RES_XML_START_ELEMENT = 0x0102;
    private static final int UTF8_FLAG = 0x100;
    private static final int TYPE_INT_DEC = 0x10;

    private AndroidManifestPatch() {
    }

    static boolean isBinaryManifest(byte[] data) {
        return data.length > 8 && (data[0] & 0xFF) == (RES_XML_TYPE & 0xFF) && (data[1] & 0xFF) == 0;
    }

    static int readTargetSdkVersion(byte[] data) {
        Integer value = findAttribute(data, "targetSdkVersion");
        return value == null ? -1 : value;
    }

    /** Rewrites targetSdkVersion; returns false when the attribute is absent. */
    static boolean setTargetSdkVersion(byte[] data, int sdkVersion) {
        return writeAttribute(data, "targetSdkVersion", sdkVersion);
    }

    private static Integer findAttribute(byte[] data, String attributeName) {
        return readAttribute(data, attributeName);
    }

    private static Integer readAttribute(byte[] data, String attributeName) {
        if (!isBinaryManifest(data)) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int position = 8;
        List<String> strings = null;
        while (position + 8 <= data.length) {
            int type = buffer.getShort(position) & 0xFFFF;
            int headerSize = buffer.getShort(position + 2) & 0xFFFF;
            int size = buffer.getInt(position + 4);
            if (size <= 0 || position + size > data.length) {
                break;
            }
            if (type == RES_STRING_POOL_TYPE) {
                strings = parseStringPool(data, position, headerSize);
            } else if (type == RES_XML_START_ELEMENT && strings != null) {
                Integer found = readStartElementAttribute(data, buffer, position, strings, attributeName);
                if (found != null) {
                    return found;
                }
            }
            position += size;
        }
        return null;
    }

    private static boolean writeAttribute(byte[] data, String attributeName, int value) {
        if (!isBinaryManifest(data)) {
            return false;
        }
        ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int position = 8;
        List<String> strings = null;
        while (position + 8 <= data.length) {
            int type = buffer.getShort(position) & 0xFFFF;
            int headerSize = buffer.getShort(position + 2) & 0xFFFF;
            int size = buffer.getInt(position + 4);
            if (size <= 0 || position + size > data.length) {
                break;
            }
            if (type == RES_STRING_POOL_TYPE) {
                strings = parseStringPool(data, position, headerSize);
            } else if (type == RES_XML_START_ELEMENT && strings != null) {
                if (writeStartElementAttribute(data, buffer, position, strings, attributeName, value)) {
                    return true;
                }
            }
            position += size;
        }
        return false;
    }

    private static Integer readStartElementAttribute(byte[] data, ByteBuffer buffer, int chunk,
                                                    List<String> strings, String attributeName) {
        int attributeStart = buffer.getShort(chunk + 24) & 0xFFFF;
        int attributeSize = buffer.getShort(chunk + 26) & 0xFFFF;
        int attributeCount = buffer.getShort(chunk + 28) & 0xFFFF;
        int base = chunk + 16 + attributeStart;
        for (int i = 0; i < attributeCount; i++) {
            int attribute = base + i * attributeSize;
            int nameIndex = buffer.getInt(attribute + 4);
            String name = nameIndex >= 0 && nameIndex < strings.size() ? strings.get(nameIndex) : null;
            if (attributeName.equals(name)) {
                return buffer.getInt(attribute + 16);
            }
        }
        return null;
    }

    private static boolean writeStartElementAttribute(byte[] data, ByteBuffer buffer, int chunk,
                                                      List<String> strings, String attributeName, int value) {
        int attributeStart = buffer.getShort(chunk + 24) & 0xFFFF;
        int attributeSize = buffer.getShort(chunk + 26) & 0xFFFF;
        int attributeCount = buffer.getShort(chunk + 28) & 0xFFFF;
        int base = chunk + 16 + attributeStart;
        for (int i = 0; i < attributeCount; i++) {
            int attribute = base + i * attributeSize;
            int nameIndex = buffer.getInt(attribute + 4);
            String name = nameIndex >= 0 && nameIndex < strings.size() ? strings.get(nameIndex) : null;
            if (attributeName.equals(name)) {
                buffer.putShort(attribute + 12, (short) 8);
                buffer.put(attribute + 14, (byte) 0);
                buffer.put(attribute + 15, (byte) TYPE_INT_DEC);
                buffer.putInt(attribute + 16, value);
                return true;
            }
        }
        return false;
    }

    private static List<String> parseStringPool(byte[] data, int chunkStart, int headerSize) {
        ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int stringCount = buffer.getInt(chunkStart + 8);
        int flags = buffer.getInt(chunkStart + 16);
        int stringsStart = buffer.getInt(chunkStart + 20);
        boolean utf8 = (flags & UTF8_FLAG) != 0;
        int offsetsBase = chunkStart + (headerSize > 0 ? headerSize : 28);
        int dataBase = chunkStart + stringsStart;
        List<String> strings = new ArrayList<>(Math.max(stringCount, 0));
        for (int i = 0; i < stringCount; i++) {
            int offset = buffer.getInt(offsetsBase + i * 4);
            strings.add(readString(data, dataBase + offset, utf8));
        }
        return strings;
    }

    private static String readString(byte[] data, int offset, boolean utf8) {
        if (offset < 0 || offset + 2 > data.length) {
            return "";
        }
        if (utf8) {
            int length = data[offset] & 0xFF;
            int cursor = offset + 1;
            if ((length & 0x80) != 0) {
                length = ((length & 0x7F) << 8) | (data[cursor] & 0xFF);
                cursor++;
            }
            if (cursor + length > data.length) {
                length = data.length - cursor;
            }
            return new String(data, cursor, length, java.nio.charset.StandardCharsets.UTF_8);
        }
        int length = (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
        int cursor = offset + 2;
        if ((length & 0x8000) != 0) {
            length = ((length & 0x7FFF) << 16) | ((data[cursor] & 0xFF) | ((data[cursor + 1] & 0xFF) << 8));
            cursor += 2;
        }
        if (cursor + length * 2 > data.length) {
            length = Math.max(0, (data.length - cursor) / 2);
        }
        return new String(data, cursor, length * 2, java.nio.charset.StandardCharsets.UTF_16LE);
    }
}
