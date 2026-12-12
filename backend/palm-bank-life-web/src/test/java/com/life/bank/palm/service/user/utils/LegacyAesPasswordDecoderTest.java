package com.life.bank.palm.service.user.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LegacyAesPasswordDecoderTest {

    @Test
    void shouldReturnNullForMissingCiphertext() {
        assertNull(LegacyAesPasswordDecoder.decode(null, "0123456789abcdef"));
    }

    @Test
    void shouldReturnNullForInvalidBase64OrCiphertext() {
        assertNull(LegacyAesPasswordDecoder.decode("not-base64!", "0123456789abcdef"));
        assertNull(LegacyAesPasswordDecoder.decode("YQ==", "0123456789abcdef"));
    }

    @Test
    void shouldKeepLegacyInvalidKeyLengthBehavior() {
        assertNull(LegacyAesPasswordDecoder.decode("YQ==", "short-key"));
    }

    @Test
    void shouldKeepMissingKeyFailureExplicit() {
        assertThrows(RuntimeException.class, () -> LegacyAesPasswordDecoder.decode("YQ==", null));
        assertThrows(RuntimeException.class, () -> LegacyAesPasswordDecoder.decode("YQ==", ""));
    }
}
