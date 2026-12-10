import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Random;
import java.util.function.Function;
import org.bouncycastle.crypto.bls.BLS12_381BasicScheme;
import org.bouncycastle.crypto.bls.BLS12_381G1;
import org.bouncycastle.crypto.bls.BLS12_381G2;
import org.bouncycastle.crypto.bls.BLS12_381G2HashToCurve;
import org.bouncycastle.crypto.bls.BLS12_381G2Point;
import org.bouncycastle.crypto.bls.BLS12_381Serialization;
import org.bouncycastle.crypto.params.BLSParameters;
import org.bouncycastle.crypto.params.BLSPrivateKeyParameters;
import org.bouncycastle.crypto.params.BLSPublicKeyParameters;
import org.bouncycastle.crypto.signers.BLSSigner;

/** Complete consumer calls compiled against the pinned current upstream tree. */
public final class CurrentBlsCalls {
    private CurrentBlsCalls() { }
    public static final class Hash implements Function<byte[], byte[]> {
        private final BLS12_381G2HashToCurve hash = new BLS12_381G2HashToCurve(BLS12_381BasicScheme.DST);
        public byte[] apply(byte[] message) { return BLS12_381Serialization.compressG2(hash.hashToCurve(message)); }
    }
    public static final class Decompress implements Function<byte[], byte[]> {
        public byte[] apply(byte[] encoding) {
            try { return BLS12_381Serialization.compressG2(BLS12_381Serialization.decompressG2(encoding)); }
            catch (IllegalArgumentException invalid) { return (invalid.getClass().getName() + ":" + invalid.getMessage()).getBytes(StandardCharsets.UTF_8); }
        }
    }
    public static final class Verify implements Function<byte[], byte[]> {
        private final BLSPublicKeyParameters key = new BLSPublicKeyParameters(BLSParameters.bls12_381,
            BLS12_381G1.getGenerator(BLS12_381G1.createCurve()).multiply(BigInteger.valueOf(7)));
        public byte[] apply(byte[] input) {
            BLSSigner signer = new BLSSigner(); signer.init(false, key);
            signer.update(input, 0, input.length - 96);
            return new byte[]{(byte)(signer.verifySignature(Arrays.copyOfRange(input, input.length - 96, input.length)) ? 1 : 0)};
        }
    }
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Supply a prepared-input parent directory");
        Path root = Paths.get(args[0]);
        for (String name : new String[]{"hash32", "hash256", "decompress", "verify"}) Files.createDirectories(root.resolve(name));
        byte[] key = new byte[32]; key[31] = 7;
        BLSPrivateKeyParameters privateKey = new BLSPrivateKeyParameters(BLSParameters.bls12_381, key);
        Random random = new Random(1210381L);
        for (int i = 0; i < 16; ++i) {
            String name = String.format("%02d.bin", i);
            byte[] message = new byte[32], longer = new byte[256]; random.nextBytes(message); random.nextBytes(longer);
            Files.write(root.resolve("hash32").resolve(name), message);
            Files.write(root.resolve("hash256").resolve(name), longer);
            BLS12_381G2Point point = BLS12_381G2.getGenerator().multiply(BigInteger.valueOf(i + 1));
            Files.write(root.resolve("decompress").resolve(name), BLS12_381Serialization.compressG2(point));
            BLSSigner signer = new BLSSigner(); signer.init(true, privateKey); signer.update(message, 0, message.length);
            byte[] signature = signer.generateSignature(), input = new byte[message.length + signature.length];
            System.arraycopy(message, 0, input, 0, message.length); System.arraycopy(signature, 0, input, message.length, signature.length);
            if (new Verify().apply(input)[0] != 1) throw new IllegalStateException("Prepared signature did not verify");
            Files.write(root.resolve("verify").resolve(name), input);
        }
    }
}
