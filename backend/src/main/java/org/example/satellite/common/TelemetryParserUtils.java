package org.example.satellite.common;

import org.example.satellite.telemetry.pojo.TelemetryParamDef;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * 遥测原始码值读取工具。
 *
 * <p>只负责从 APID 起始的包中读取 rawValue，不负责工程值转换。</p>
 * <ul>
 *     <li>bit / bitsN 按 bit_offset 从低位开始提取；</li>
 *     <li>Uint / Ulong / DateTimeS 按无符号大端读取；</li>
 *     <li>Int / Long 按有符号大端读取；</li>
 *     <li>Float / Double 按 IEEE754 大端读取。</li>
 * </ul>
 */
public final class TelemetryParserUtils {

    private TelemetryParserUtils() {
    }

    public static Object parse(String telemetryHex, TelemetryParamDef def) {
        return parse(telemetryHex, def, false);
    }

    public static Object parse(String telemetryHex, TelemetryParamDef def, boolean useBitOffset) {
        if (telemetryHex == null || def == null) {
            return null;
        }

        byte[] packet = hexToBytes(telemetryHex);
        Integer byteOffset = def.getByteOffset();
        Integer dataLen = def.getDataLen();
        int offset = byteOffset == null ? 0 : byteOffset;
        int len = dataLen == null ? 1 : dataLen;
        String type = def.getDataType() == null
                ? "uint"
                : def.getDataType().trim().toLowerCase();

        if (offset < 0 || len <= 0 || offset + len > packet.length) {
            throw new IllegalArgumentException("参数 " + def.getParamCode()
                    + " 超出包范围: offset=" + offset + ", len=" + len
                    + ", packetLen=" + packet.length);
        }

        if (useBitOffset || isBitFieldType(type)) {
            return readBits(packet, offset, getBitOffset(def), bitLength(type));
        }

        switch (type) {
            case "uint":
            case "ulong":
            case "datetimes":
                return readUnsignedBigEndian(packet, offset, len);
            case "int":
            case "long":
                return readSignedBigEndian(packet, offset, len);
            case "float":
                requireLength(def, len, 4);
                return ByteBuffer.wrap(packet, offset, 4)
                        .order(ByteOrder.BIG_ENDIAN).getFloat();
            case "double":
                requireLength(def, len, 8);
                return ByteBuffer.wrap(packet, offset, 8)
                        .order(ByteOrder.BIG_ENDIAN).getDouble();
            case "hexstring":
                return bytesToHex(packet, offset, len);
            default:
                return readUnsignedBigEndian(packet, offset, len);
        }
    }

    private static boolean isBitFieldType(String type) {
        return "bit".equals(type)
                || "bool".equals(type)
                || "boolean".equals(type)
                || type.matches("bits[1-8]");
    }

    private static int bitLength(String type) {
        return type.matches("bits[1-8]")
                ? Integer.parseInt(type.substring(4))
                : 1;
    }

    private static int getBitOffset(TelemetryParamDef def) {
        Integer bitOffset = def.getBitOffset();
        return bitOffset == null ? 0 : bitOffset;
    }

    /**
     * bitOffset 按低位起算：0 表示最低位，7 表示最高位。
     */
    private static int readBits(byte[] packet, int offset, int bitOffset, int bitLength) {
        if (bitOffset < 0 || bitLength < 1 || bitOffset + bitLength > 8) {
            throw new IllegalArgumentException("非法位域: bitOffset=" + bitOffset
                    + ", bitLength=" + bitLength);
        }
        int byteValue = packet[offset] & 0xFF;
        int mask = (1 << bitLength) - 1;
        return (byteValue >> bitOffset) & mask;
    }

    private static long readUnsignedBigEndian(byte[] data, int offset, int len) {
        if (len > Long.BYTES) {
            throw new IllegalArgumentException("无符号整数长度超过 8 字节: " + len);
        }
        long value = 0L;
        for (int i = 0; i < len; i++) {
            value = (value << 8) | (data[offset + i] & 0xFFL);
        }
        return value;
    }

    private static long readSignedBigEndian(byte[] data, int offset, int len) {
        if (len < 1 || len > Long.BYTES) {
            throw new IllegalArgumentException("有符号整数长度非法: " + len);
        }
        long value = readUnsignedBigEndian(data, offset, len);
        int bits = len * 8;
        if (bits < 64 && (value & (1L << (bits - 1))) != 0L) {
            value -= 1L << bits;
        }
        return value;
    }

    private static void requireLength(TelemetryParamDef def, int actual, int expected) {
        if (actual != expected) {
            throw new IllegalArgumentException("参数 " + def.getParamCode()
                    + " 长度必须为 " + expected + " 字节，实际为 " + actual);
        }
    }

    private static byte[] hexToBytes(String hex) {
        String value = hex.trim();
        if (value.length() % 2 != 0 || !value.matches("(?i)^[0-9a-f]+$")) {
            throw new IllegalArgumentException("非法 HEX 字符串");
        }
        byte[] bytes = new byte[value.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        }
        return bytes;
    }

    private static String bytesToHex(byte[] bytes, int offset, int len) {
        StringBuilder builder = new StringBuilder(len * 2);
        for (int i = offset; i < offset + len; i++) {
            builder.append(String.format("%02X", bytes[i] & 0xFF));
        }
        return builder.toString();
    }
}
