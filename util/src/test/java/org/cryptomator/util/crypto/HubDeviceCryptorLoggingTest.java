package org.cryptomator.util.crypto;

import com.nimbusds.jose.EncryptionMethod;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWEAlgorithm;
import com.nimbusds.jose.JWEHeader;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.ECDHEncrypter;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;

import org.cryptomator.cryptolib.api.MasterkeyLoadingFailedException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.text.ParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.stream.Stream;

import timber.log.Timber;

/**
 * A decrypted Hub JWE holds the vault key or the user's private keys. When its payload can't be read, neither the log
 * nor the thrown exception may contain any of it.
 */
public class HubDeviceCryptorLoggingTest {

	private static final String SECRET_KEY = Base64.getEncoder().encodeToString(sequence(63, 1));
	private static final String SECRET_ECDH_KEY = Base64.getEncoder().encodeToString(sequence(63, 70));
	private static final String SECRET_ECDSA_KEY = Base64.getEncoder().encodeToString(sequence(63, 140));
	private static final List<String> SECRETS = List.of(SECRET_KEY, SECRET_ECDH_KEY, SECRET_ECDSA_KEY);

	private final RecordingTree log = new RecordingTree();
	private ECKey recipient;

	@BeforeEach
	public void setup() throws JOSEException {
		recipient = new ECKeyGenerator(Curve.P_384).generate();
		Timber.plant(log);
	}

	@AfterEach
	public void tearDown() {
		Timber.uproot(log);
	}

	static Stream<Arguments> unreadablePayloads() {
		return Stream.of( //
				Arguments.of("not JSON", SECRET_KEY), //
				Arguments.of("key field missing", "{\"ecdhPrivateKey\":\"" + SECRET_ECDH_KEY + "\",\"ecdsaPrivateKey\":\"" + SECRET_ECDSA_KEY + "\"}"), //
				Arguments.of("key field not a string", "{\"key\":[\"" + SECRET_KEY + "\"]}"), //
				Arguments.of("key field not Base64", "{\"key\":\"" + SECRET_KEY + "?\"}"), //
				Arguments.of("key field is no valid key", "{\"key\":\"" + SECRET_KEY + "\",\"ecdhPrivateKey\":\"" + SECRET_ECDH_KEY + "\",\"ecdsaPrivateKey\":\"" + SECRET_ECDSA_KEY + "\"}") //
		);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("unreadablePayloads")
	public void testUnreadableVaultKeyPayloadIsNotLogged(String name, String payload) throws Exception {
		var jwe = encryptForRecipient(payload);
		var privateKey = recipient.toECPrivateKey();

		var e = Assertions.assertThrows(MasterkeyLoadingFailedException.class, () -> HubDeviceCryptor.decryptVaultKey(jwe, privateKey));

		assertNoSecretIn(e);
		assertFailureLoggedWithoutSecrets();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("unreadablePayloads")
	public void testUnreadableUserKeyPayloadIsNotLogged(String name, String payload) throws Exception {
		var jwe = encryptForRecipient(payload);
		var deviceKey = recipient.toPrivateKey();

		var e = Assertions.assertThrows(MasterkeyLoadingFailedException.class, () -> HubDeviceCryptor.decryptUserKey(jwe, deviceKey));

		assertNoSecretIn(e);
		assertFailureLoggedWithoutSecrets();
	}

	private JWEObject encryptForRecipient(String payload) throws JOSEException, ParseException {
		var header = new JWEHeader.Builder(JWEAlgorithm.ECDH_ES, EncryptionMethod.A256GCM).build();
		var jwe = new JWEObject(header, new Payload(payload));
		jwe.encrypt(new ECDHEncrypter(recipient.toECPublicKey()));
		return JWEObject.parse(jwe.serialize());
	}

	private void assertFailureLoggedWithoutSecrets() {
		Assertions.assertEquals(1, log.messages.size(), "the failure is logged once");
		for (var message : log.messages) {
			assertNoSecretIn(message);
		}
	}

	private static void assertNoSecretIn(Throwable throwable) {
		for (var t = throwable; t != null; t = t.getCause()) {
			assertNoSecretIn(String.valueOf(t.getMessage()));
		}
	}

	private static void assertNoSecretIn(String text) {
		for (var secret : SECRETS) {
			Assertions.assertFalse(text.contains(secret), () -> "must not contain payload content: " + text);
		}
	}

	private static byte[] sequence(int length, int first) {
		var bytes = new byte[length];
		for (int i = 0; i < length; i++) {
			bytes[i] = (byte) (first + i);
		}
		return bytes;
	}

	private static class RecordingTree extends Timber.Tree {

		private final List<String> messages = new ArrayList<>();

		@Override
		protected void log(int priority, String tag, String message, Throwable t) {
			messages.add(message);
		}
	}
}
