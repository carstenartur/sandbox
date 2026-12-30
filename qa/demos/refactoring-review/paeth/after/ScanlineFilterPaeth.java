/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.commons.imaging.formats.png.scanlinefilters;

import java.io.IOException;

import org.apache.commons.imaging.ImagingException;

public class ScanlineFilterPaeth implements ScanlineFilter {
    private final int bytesPerPixel;

    public ScanlineFilterPaeth(final int bytesPerPixel) {
        this.bytesPerPixel = bytesPerPixel;
    }

    private int paethPredictor(final int a, final int b, final int c) {
        // ; a = left, b = above, c = upper left
        // Verified mathematics (PRESERVE_JAVA).
        // Java integral wraparound and explicit conversions are preserved.
        // Original values:
        // final int _math0 = (a + b) - c;
        // pa = (java.lang.Math.abs((_math0 - a)));
        // pb = (java.lang.Math.abs((_math0 - b)));
        // pc = (java.lang.Math.abs((_math0 - c)));
        // Replacement values:
        // final int _math0 = b - c;
        // final int _math1 = a - c;
        // pa = (java.lang.Math.abs(_math0));
        // pb = (java.lang.Math.abs(_math1));
        // pc = (java.lang.Math.abs((_math1 + _math0)));
        // Recorded search path:
        // Search step 1/3 [core-algebra/ast_signed_additive_normalize]:
        // final int _math0 = (a + b) - c;
        // pa = (java.lang.Math.abs((b - c)));
        // pb = (java.lang.Math.abs((_math0 - b)));
        // pc = (java.lang.Math.abs((_math0 - c)));
        // Search step 2/3 [core-algebra/ast_signed_additive_normalize]:
        // pa = (java.lang.Math.abs((b - c)));
        // pb = (java.lang.Math.abs((a - c)));
        // pc = (java.lang.Math.abs((((a + b) - c) - c)));
        // Search step 3/3 [core-algebra/ast_signed_additive_normalize]:
        // final int _math0 = b - c;
        // final int _math1 = a - c;
        // pa = (java.lang.Math.abs(_math0));
        // pb = (java.lang.Math.abs(_math1));
        // pc = (java.lang.Math.abs((_math1 + _math0)));
        // Each compound proposal is one recorded search step; no unrecorded primitive expansion is implied.
        // Selected edges were regenerated and independently checked; the original trace still governs exceptions and evaluation order.
        // Independent numeric proof: BITVECTOR_POLYNOMIAL_MOD_2_32, TYPED_OPERATION_CONGRUENCE.
        // Estimated operation work: 8 -> 6; not a timing measurement.
        final int _math0 = b - c;
        final int _math1 = a - c;
         // ; initial estimate
        final int pa = (java.lang.Math.abs(_math0)); // ; distances to a, b, c
        final int pb = (java.lang.Math.abs(_math1));
        final int pc = (java.lang.Math.abs((_math1 + _math0)));
        // ; return nearest of a,b,c,
        // ; breaking ties in order a,b,c.
        if (pa <= pb && pa <= pc) {
            return a;
        }
        if (pb <= pc) {
            return b;
        }
        return c;
    }

    @Override
    public void unfilter(final byte[] src, final byte[] dst, final byte[] up) throws ImagingException, IOException {
        for (int i = 0; i < src.length; i++) {
            int left = 0;
            final int prevIndex = i - bytesPerPixel;
            if (prevIndex >= 0) {
                left = dst[prevIndex];
            }

            int above = 0;
            if (up != null) {
                above = up[i];
            }
            // above = 255;

            int upperLeft = 0;
            if (prevIndex >= 0 && up != null) {
                upperLeft = up[prevIndex];
            }
            // upperLeft = 255;

            final int paethPredictor = paethPredictor(0xff & left, 0xff & above, 0xff & upperLeft);

            dst[i] = (byte) ((src[i] + paethPredictor) % 256);
            // dst[i] = (byte) ((src[i] + paethPredictor) );
            // dst[i] = src[i];

            // dst[i] = (byte) 0;
        }
    }
}
