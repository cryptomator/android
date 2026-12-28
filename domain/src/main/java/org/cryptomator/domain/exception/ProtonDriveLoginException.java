package org.cryptomator.domain.exception;

/**
 * A Proton Drive login that needs more than the entered credentials or can't be done by this app.
 */
public class ProtonDriveLoginException extends BackendException {

	public enum Reason {
		HUMAN_VERIFICATION_REQUIRED, //
		TWO_FACTOR_CODE_REQUIRED, //
		TWO_FACTOR_CODE_REJECTED, //
		MAILBOX_PASSWORD_REQUIRED, //
		MAILBOX_PASSWORD_AND_NEW_TWO_FACTOR_CODE_REQUIRED, //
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
