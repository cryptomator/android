package org.cryptomator.domain.exception;

/**
 * A Proton Drive login that needs more than the entered credentials or can't be done by this app.
 */
public class ProtonDriveLoginException extends BackendException {

	public enum Reason {
		HUMAN_VERIFICATION_REQUIRED, //
		TWO_FACTOR_CODE_REQUIRED, //
		MAILBOX_PASSWORD_REQUIRED, //
		SECURITY_KEY_UNSUPPORTED
	}

	private final Reason reason;

	public ProtonDriveLoginException(Reason reason) {
		super(reason.name());
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}
