/* Copyright (c) 2026 Carsten Hammer. SPDX-License-Identifier: EPL-2.0 */
package org.sandbox.math.qa;

import java.security.SecureRandom;
import java.util.Random;
import org.bouncycastle.pqc.crypto.hqc.HQCKEMExtractor;
import org.bouncycastle.pqc.crypto.hqc.HQCKEMGenerator;
import org.bouncycastle.pqc.crypto.hqc.HQCKeyGenerationParameters;
import org.bouncycastle.pqc.crypto.hqc.HQCKeyPairGenerator;
import org.bouncycastle.pqc.crypto.hqc.HQCParameters;
import org.bouncycastle.pqc.crypto.hqc.HQCPrivateKeyParameters;
import org.bouncycastle.crypto.params.AsymmetricKeyParameter;

/** Complete consumer calls, loaded together with one isolated source-compiled Bouncy Castle cohort. */
public final class HqcWorkspaceHarness {
    private final HQCKEMGenerator generator;
    private final HQCKEMExtractor extractor;
    private final AsymmetricKeyParameter publicKey;
    private final byte[] encapsulation, invalid;

    public HqcWorkspaceHarness(int strength) {
        var parameters = switch (strength) {
            case 128 -> HQCParameters.hqc128;
            case 192 -> HQCParameters.hqc192;
            case 256 -> HQCParameters.hqc256;
            default -> throw new IllegalArgumentException("HQC strength");
        };
        var random = new DeterministicRandom();
        var keys = new HQCKeyPairGenerator();
        keys.init(new HQCKeyGenerationParameters(random, parameters));
        var pair = keys.generateKeyPair();
        publicKey = pair.getPublic();
        generator = new HQCKEMGenerator(random);
        extractor = new HQCKEMExtractor((HQCPrivateKeyParameters) pair.getPrivate());
        var result = generator.generateEncapsulated(publicKey);
        encapsulation = result.getEncapsulation(); invalid = encapsulation.clone();
        invalid[0] ^= 1;
        if (!java.util.Arrays.equals(result.getSecret(), extractor.extractSecret(encapsulation)))
            throw new IllegalStateException("HQC setup round trip");
    }

    public byte[] encapsulate() {
        var result = generator.generateEncapsulated(publicKey);
        byte[] secret = result.getSecret(), cipher = result.getEncapsulation();
        byte[] combined = java.util.Arrays.copyOf(cipher, cipher.length + secret.length);
        System.arraycopy(secret, 0, combined, cipher.length, secret.length);
        return combined;
    }
    public byte[] decapsulate() { return extractor.extractSecret(encapsulation); }
    public byte[] reject() { return extractor.extractSecret(invalid); }

    private static final class DeterministicRandom extends SecureRandom {
        private static final long serialVersionUID = 1L;
        private final Random source = new Random(0x484351);
        @Override public void nextBytes(byte[] bytes) { source.nextBytes(bytes); }
    }
}
