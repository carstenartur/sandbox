/* SPDX-License-Identifier: EPL-2.0 */
import java.util.HexFormat;

public class Bytes {
    public static void main(String[] args) throws Exception {
        check("Export", "C3 A9", Export.encode("é"));
        check("Label", "C3 A9", Label.encode("é"));
        check("Latin-1", "E9", Other.latin("é"));
        check("Device", "2A", Other.custom(new Other.Device()));
    }

    private static void check(String call, String expected, byte[] result) {
        String actual = HexFormat.ofDelimiter(" ").withUpperCase().formatHex(result);
        System.out.println(call + " " + actual);
        if (!expected.equals(actual)) throw new AssertionError(call + " expected " + expected);
    }
}
