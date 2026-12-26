package org.cryptomator.domain.exception;

/**
 * Thrown if only the whole file can be read, because the cloud or its server doesn't support reading parts of it or
 * doesn't tell the versions of the file apart.
 */
public class PartialReadNotSupportedException extends BackendException {

	public PartialReadNotSupportedException(String message) {
		super(message);
	}
}
