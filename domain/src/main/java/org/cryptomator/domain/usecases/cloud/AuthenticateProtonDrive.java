package org.cryptomator.domain.usecases.cloud;

import org.cryptomator.domain.ProtonDriveCloud;
import org.cryptomator.domain.ProtonDriveCredentials;
import org.cryptomator.domain.exception.BackendException;
import org.cryptomator.domain.repository.ProtonDriveRepository;
import org.cryptomator.generator.Parameter;
import org.cryptomator.generator.UseCase;

@UseCase
class AuthenticateProtonDrive {

	private final ProtonDriveRepository protonDriveRepository;
	private final ProtonDriveCredentials credentials;

	public AuthenticateProtonDrive(ProtonDriveRepository protonDriveRepository, @Parameter ProtonDriveCredentials credentials) {
		this.protonDriveRepository = protonDriveRepository;
		this.credentials = credentials;
	}

	public ProtonDriveCloud execute() throws BackendException {
		return protonDriveRepository.authenticate(credentials);
	}
}
