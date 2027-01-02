package com.winlator.cmod.core;

import java.nio.charset.Charset;

/** Cut down for Exile4Android to what the display server uses. */
public abstract class StringUtils {
    public static String fromANSIString(byte[] bytes, Charset charset) {
        String value = charset != null ? new String(bytes, charset) : new String(bytes);
        int indexOfNull = value.indexOf('\0');
        return indexOfNull != -1 ? value.substring(0, indexOfNull) : value;
    }
}
