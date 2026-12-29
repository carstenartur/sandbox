/* SPDX-License-Identifier: EPL-2.0 */
public class Other {
    static byte[] latin(String text) throws java.io.UnsupportedEncodingException {
        return text.getBytes("ISO-8859-1");
    }

    static class Device {
        byte[] getBytes(String name) { return new byte[] { 42 }; }
        byte[] getBytes(java.nio.charset.Charset charset) { return new byte[] { 99 }; }
    }

    static byte[] custom(Device device) { return device.getBytes("UTF-8"); }
}
