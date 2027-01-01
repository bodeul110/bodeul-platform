package com.example.bodeul.domain.model;

/** 문의에만 쓰는 축소 JPEG 한 장. 파일명, URI 및 원본 경로를 보관하지 않는다. */
public final class SupportPhoto {
    public static final int MAX_BYTES = 96 * 1024;
    private final byte[] bytes;

    private SupportPhoto(byte[] data) { bytes = data.clone(); }

    public static SupportPhoto fromJpeg(byte[] data) {
        if (data == null || data.length < 4 || data.length > MAX_BYTES
                || data[0] != (byte) 0xff || data[1] != (byte) 0xd8
                || data[data.length - 2] != (byte) 0xff || data[data.length - 1] != (byte) 0xd9) return null;
        return new SupportPhoto(data);
    }

    public byte[] bytes() { return bytes.clone(); }
}
