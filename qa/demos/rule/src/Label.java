/* SPDX-License-Identifier: EPL-2.0 */
public class Label {
    public static byte[] encode(String label) throws java.io.UnsupportedEncodingException {
        return label.getBytes("UTF-8");
    }
}
