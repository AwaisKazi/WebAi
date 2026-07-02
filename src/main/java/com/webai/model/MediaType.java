package com.webai.model;

public enum MediaType {
    AUDIO("audio"),
    VIDEO("video"),
    IMAGE("image");

    private final String value;

    MediaType(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public static MediaType fromString(String type) {
        for (MediaType mt : values()) {
            if (mt.value.equalsIgnoreCase(type)) {
                return mt;
            }
        }
        throw new IllegalArgumentException("Unknown media type: " + type
                + ". Supported: audio, video, image");
    }
}
