package org.cryptomator.domain.usecases.cloud;

import org.cryptomator.domain.ProtonDriveCloud;
import org.cryptomator.domain.ProtonDriveCredentials;
import org.cryptomator.domain.exception.BackendException;
import org.cryptomator.domain.repository.ProtonDriveRepository;
import org.cryptomator.generator.Parameter;
import org.cryptomator.generator.UseCase;

@UseCase
class ReauthenticateProtonDrive {

	private final ProtonDriveRepository protonDriveRepository;
	private final ProtonDriveCloud cloud;
	private final ProtonDriveCredentials credentials;

	public ReauthenticateProtonDrive(ProtonDriveRepository protonDriveRepository, @Parameter ProtonDriveCloud cloud, @Parameter ProtonDriveCredentials credentials) {
		this.protonDriveRepository = protonDriveRepository;
		this.cloud = cloud;
		this.credentials = credentials;
	}

	public ProtonDriveCloud execute() throws BackendException {
		return protonDriveRepository.reauthenticate(cloud, credentials);
	}
}
