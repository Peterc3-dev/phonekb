package com.phonekb;

/**
 * Pure, framework-independent HID lookup helpers.
 *
 * <p>This class intentionally has <em>no</em> Android dependencies so the
 * keyboard/mouse encoding logic can be unit-tested on a plain JVM. The values
 * here are USB HID Usage IDs (Usage Page 0x07, "Keyboard/Keypad") together with
 * the boot-keyboard modifier bitmask.
 *
 * <p>Modifier bitmask (matches the USB HID boot keyboard report, byte 0):
 * <ul>
 *   <li>0x01 = Left Ctrl</li>
 *   <li>0x02 = Left Shift</li>
 *   <li>0x04 = Left Alt</li>
 *   <li>0x08 = Left GUI (Meta/Win/Cmd)</li>
 * </ul>
 */
public final class HidMap {

    public static final int MOD_CTRL  = 0x01;
    public static final int MOD_SHIFT = 0x02;
    public static final int MOD_ALT   = 0x04;
    public static final int MOD_GUI   = 0x08;

    private HidMap() {
        // utility class — not instantiable
    }

    /**
     * Maps an ASCII character to a {@code {modifier, usageId}} pair.
     *
     * <p>The returned array always has length 2. {@code result[0]} is the
     * modifier bitmask (0 or {@link #MOD_SHIFT}); {@code result[1]} is the HID
     * usage id. Characters with no mapping return {@code {0, 0}} — a usage id of
     * 0 means "no key" and callers must skip it.
     *
     * @param ch character to translate
     * @return a 2-element array {@code {modifier, usageId}}
     */
    public static int[] charToHid(char ch) {
        if (ch >= 'a' && ch <= 'z') return new int[]{0, 4 + (ch - 'a')};
        if (ch >= 'A' && ch <= 'Z') return new int[]{MOD_SHIFT, 4 + (ch - 'A')};
        if (ch >= '1' && ch <= '9') return new int[]{0, 30 + (ch - '1')};
        if (ch == '0') return new int[]{0, 39};
        switch (ch) {
            case ' ':  return new int[]{0, 44};
            case '\n': return new int[]{0, 40};
            case '\t': return new int[]{0, 43};
            case '-':  return new int[]{0, 45};
            case '=':  return new int[]{0, 46};
            case '[':  return new int[]{0, 47};
            case ']':  return new int[]{0, 48};
            case '\\': return new int[]{0, 49};
            case ';':  return new int[]{0, 51};
            case '\'': return new int[]{0, 52};
            case '`':  return new int[]{0, 53};
            case ',':  return new int[]{0, 54};
            case '.':  return new int[]{0, 55};
            case '/':  return new int[]{0, 56};
            case '!':  return new int[]{MOD_SHIFT, 30};
            case '@':  return new int[]{MOD_SHIFT, 31};
            case '#':  return new int[]{MOD_SHIFT, 32};
            case '$':  return new int[]{MOD_SHIFT, 33};
            case '%':  return new int[]{MOD_SHIFT, 34};
            case '^':  return new int[]{MOD_SHIFT, 35};
            case '&':  return new int[]{MOD_SHIFT, 36};
            case '*':  return new int[]{MOD_SHIFT, 37};
            case '(':  return new int[]{MOD_SHIFT, 38};
            case ')':  return new int[]{MOD_SHIFT, 39};
            case '_':  return new int[]{MOD_SHIFT, 45};
            case '+':  return new int[]{MOD_SHIFT, 46};
            case '{':  return new int[]{MOD_SHIFT, 47};
            case '}':  return new int[]{MOD_SHIFT, 48};
            case '|':  return new int[]{MOD_SHIFT, 49};
            case ':':  return new int[]{MOD_SHIFT, 51};
            case '"':  return new int[]{MOD_SHIFT, 52};
            case '~':  return new int[]{MOD_SHIFT, 53};
            case '<':  return new int[]{MOD_SHIFT, 54};
            case '>':  return new int[]{MOD_SHIFT, 55};
            case '?':  return new int[]{MOD_SHIFT, 56};
            default:   return new int[]{0, 0};
        }
    }

    /**
     * Returns true when the given character has a known HID mapping (i.e. it
     * would actually be emitted as a keystroke).
     */
    public static boolean isPrintable(char ch) {
        return charToHid(ch)[1] != 0;
    }

    /**
     * Builds the boot-keyboard modifier byte from individual toggle states.
     *
     * @return bitmask combining {@link #MOD_CTRL}, {@link #MOD_SHIFT},
     *         {@link #MOD_ALT} and {@link #MOD_GUI}
     */
    public static int modByte(boolean ctrl, boolean shift, boolean alt, boolean gui) {
        return (ctrl ? MOD_CTRL : 0)
             | (shift ? MOD_SHIFT : 0)
             | (alt ? MOD_ALT : 0)
             | (gui ? MOD_GUI : 0);
    }

    /**
     * Clamps a relative mouse axis/wheel delta into the signed-byte range
     * [-127, 127] expected by the HID mouse report.
     */
    public static int clampDelta(int v) {
        if (v < -127) return -127;
        if (v > 127) return 127;
        return v;
    }
}
