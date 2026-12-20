package com.hospital.backend.web;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class StationAuthTest {

    @Test
    void sha256HashIs32BytesAndDeterministic() {
        byte[] h1 = StationAuth.hash("my-station-secret");
        byte[] h2 = StationAuth.hash("my-station-secret");
        byte[] h3 = StationAuth.hash("other-secret");

        assertEquals(32, h1.length);
        assertArrayEquals(h1, h2);
        assertFalse(Arrays.equals(h1, h3));
    }
}
