package org.cryptomator.util.crypto;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class CryptoByteArrayUtilsTest {

	@Test
	public void getBytesReturnsBytesAfterIv() {
		byte[] input = {1, 2, 3, 4, 5};

		assertArrayEquals(new byte[]{3, 4, 5}, CryptoByteArrayUtils.getBytes(input, 2));
	}

	@Test
	public void getBytesWithIvLengthEqualToInputLengthReturnsEmptyArray() {
		byte[] input = {1, 2, 3};

		assertArrayEquals(new byte[0], CryptoByteArrayUtils.getBytes(input, 3));
	}

	@Test
	public void getBytesWithIvLengthGreaterThanInputLengthThrowsIllegalArgumentException() {
		byte[] input = {1, 2, 3};

		IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> CryptoByteArrayUtils.getBytes(input, 5));

		assertEquals("ivLength must not exceed input array length", exception.getMessage());
	}

}
