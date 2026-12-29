/* SPDX-License-Identifier: EPL-2.0 */
public class Export {
    public static byte[] encode(String text) throws java.io.UnsupportedEncodingException {
        return text.getBytes("UTF-8");
    }
}
