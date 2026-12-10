import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;
import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import org.bouncycastle.crypto.CryptoServiceProperties;
import org.bouncycastle.crypto.CryptoServicePurpose;
import org.bouncycastle.crypto.CryptoServicesConstraints;
import org.bouncycastle.crypto.CryptoServicesRegistrar;
import org.bouncycastle.crypto.SecretWithEncapsulation;
import org.bouncycastle.pqc.crypto.ntruprime.*;

/** Complete public KEM calls; all keys and entropy are deterministic public test data. */
public final class CurrentSntruCalls {
    private static final SNTRUPrimeParameters[] PARAMETERS = {SNTRUPrimeParameters.sntrup653, SNTRUPrimeParameters.sntrup761,
        SNTRUPrimeParameters.sntrup857, SNTRUPrimeParameters.sntrup953, SNTRUPrimeParameters.sntrup1013, SNTRUPrimeParameters.sntrup1277};
    private static final Map<String, AsymmetricCipherKeyPair> KEYS = new HashMap<String, AsymmetricCipherKeyPair>();
    private CurrentSntruCalls() { }
    private static AsymmetricCipherKeyPair keys(int parameter, long seed) {
        String key = parameter + ":" + seed;
        AsymmetricCipherKeyPair result = KEYS.get(key);
        if (result == null) {
            SNTRUPrimeKeyPairGenerator generator = new SNTRUPrimeKeyPairGenerator();
            generator.init(new SNTRUPrimeKeyGenerationParameters(new FixedRandom(seed), PARAMETERS[parameter]));
            result = generator.generateKeyPair(); KEYS.put(key, result);
        }
        return result;
    }
    private abstract static class Encaps implements Function<byte[], byte[]> {
        private final SNTRUPrimePublicKeyParameters publicKey;
        Encaps(int parameter) { publicKey = (SNTRUPrimePublicKeyParameters)keys(parameter, 653761857L).getPublic(); }
        public byte[] apply(byte[] input) {
            long seed = 0; for (byte value : input) seed = (seed << 8) | (value & 255L);
            SecretWithEncapsulation result = new SNTRUPrimeKEMGenerator(new FixedRandom(seed)).generateEncapsulated(publicKey);
            byte[] secret = result.getSecret(), ciphertext = result.getEncapsulation();
            byte[] output = new byte[secret.length + ciphertext.length];
            System.arraycopy(secret, 0, output, 0, secret.length); System.arraycopy(ciphertext, 0, output, secret.length, ciphertext.length);
            return output;
        }
    }
    public static final class P653 extends Encaps { public P653() { super(0); } }
    public static final class P761 extends Encaps { public P761() { super(1); } }
    public static final class P857 extends Encaps { public P857() { super(2); } }
    public static final class P953 extends Encaps { public P953() { super(3); } }
    public static final class P1013 extends Encaps { public P1013() { super(4); } }
    public static final class P1277 extends Encaps { public P1277() { super(5); } }

    /** mode 1 mutates the externally returned public-key encoding at the first check;
     * mode 2 observes the changed helper frame and must distinguish the manual candidate. */
    public static byte[] scenario(final int parameter, long seed, final int failAt, final int mode) throws Exception {
        AsymmetricCipherKeyPair pair = keys(parameter, seed);
        SNTRUPrimePublicKeyParameters publicKey = (SNTRUPrimePublicKeyParameters)pair.getPublic();
        final byte[] borrowed = publicKey.getEncoded();
        if (mode == 1) publicKey = new SNTRUPrimePublicKeyParameters(PARAMETERS[parameter], borrowed) {
            public byte[] getEncoded() { return borrowed; }
        };
        final int[] checks = {0}; final StringBuilder trace = new StringBuilder();
        final IllegalStateException marker = new IllegalStateException("policy " + failAt);
        CryptoServicesConstraints previous = CryptoServicesRegistrar.getServicesConstraints();
        SecretWithEncapsulation result = null; String failure = "";
        try {
            CryptoServicesRegistrar.setServicesConstraints(new CryptoServicesConstraints() {
                public void check(CryptoServiceProperties properties) {
                    if (!"SHA-512".equals(properties.getServiceName()) || properties.getPurpose() != CryptoServicePurpose.ANY
                            || properties.getParams() != null) throw new AssertionError("Unexpected policy event");
                    trace.append(properties.getServiceName()).append(':').append(properties.getPurpose()).append(':')
                        .append(properties.bitsOfSecurity()).append(';');
                    ++checks[0];
                    if (mode == 1 && checks[0] == 1) borrowed[0] ^= 1;
                    if (mode == 2) for (StackTraceElement frame : Thread.currentThread().getStackTrace())
                        if (frame.getMethodName().equals("getHashWithPrivateInput")) throw new IllegalStateException("private helper observed");
                    if (checks[0] == failAt) throw marker;
                }
            });
            result = new SNTRUPrimeKEMGenerator(new FixedRandom(seed ^ 0x5EEDL)).generateEncapsulated(publicKey);
            if (failAt != 0 || checks[0] != 5) throw new AssertionError("Missing original policy event or exception");
        } catch (IllegalStateException stopped) {
            if (mode != 2 && (stopped != marker || checks[0] != failAt)) throw new AssertionError("Changed policy exception", stopped);
            failure = stopped.getClass().getName() + ":" + stopped.getMessage();
        } finally { CryptoServicesRegistrar.setServicesConstraints(previous); }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(); DataOutputStream output = new DataOutputStream(bytes);
        write(output, ((SNTRUPrimePublicKeyParameters)pair.getPublic()).getEncoded());
        write(output, ((SNTRUPrimePrivateKeyParameters)pair.getPrivate()).getEncoded());
        output.writeInt(checks[0]); output.writeUTF(trace.toString()); output.writeUTF(failure); write(output, borrowed);
        if (result != null) {
            byte[] ciphertext = result.getEncapsulation(), secret = result.getSecret(); write(output, ciphertext); write(output, secret);
            SNTRUPrimeKEMExtractor extractor = new SNTRUPrimeKEMExtractor((SNTRUPrimePrivateKeyParameters)pair.getPrivate());
            byte[] snapshot = ciphertext.clone(), extracted = extractor.extractSecret(ciphertext);
            if (!Arrays.equals(secret, extracted) || !Arrays.equals(snapshot, ciphertext)) throw new AssertionError("KEM round trip or input mutation");
            write(output, extracted);
            for (int position : new int[]{0, ciphertext.length / 2, ciphertext.length - 1}) {
                byte[] changed = ciphertext.clone(); changed[position] ^= 1; snapshot = changed.clone();
                byte[] rejected = extractor.extractSecret(changed);
                if (Arrays.equals(secret, rejected) || !Arrays.equals(snapshot, changed)) throw new AssertionError("Implicit rejection or input mutation");
                write(output, rejected); write(output, changed);
            }
        }
        output.close(); return bytes.toByteArray();
    }
    private static void write(DataOutputStream output, byte[] bytes) throws Exception { output.writeInt(bytes.length); output.write(bytes); }
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Supply a prepared-input parent directory");
        Path root = Paths.get(args[0]); Random random = new Random(653761857L);
        for (SNTRUPrimeParameters parameter : PARAMETERS) {
            Path directory = root.resolve(parameter.getName()); Files.createDirectories(directory);
            for (int i = 0; i < 16; i++) { byte[] input = new byte[8]; random.nextBytes(input); Files.write(directory.resolve(String.format("%02d.bin", i)), input); }
        }
    }
    private static final class FixedRandom extends SecureRandom {
        private static final long serialVersionUID = 1L;
        private final Random source;
        FixedRandom(long seed) { source = new Random(seed); }
        public void nextBytes(byte[] bytes) { source.nextBytes(bytes); }
    }
}
