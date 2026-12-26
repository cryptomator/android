package org.cryptomator.domain.usecases.cloud;

import org.cryptomator.domain.CloudFile;
import org.cryptomator.domain.VaultPath;
import org.cryptomator.domain.exception.BackendException;
import org.cryptomator.domain.repository.VaultDocumentRepository;
import org.cryptomator.generator.Parameter;
import org.cryptomator.generator.UseCase;

import java.util.Optional;

import static java.util.Objects.requireNonNull;

@UseCase
class FindVaultFileStream {

	private final VaultDocumentRepository vaultDocumentRepository;
	private final CloudFile file;

	public FindVaultFileStream(VaultDocumentRepository vaultDocumentRepository, @Parameter CloudFile file) {
		this.vaultDocumentRepository = vaultDocumentRepository;
		this.file = file;
	}

	/**
	 * @return the documentId of the file if the documents provider streams it, empty if it has to be downloaded first
	 */
	public Optional<String> execute() throws BackendException {
		VaultPath path = requireNonNull(vaultDocumentRepository.currentPathOf(file), "Not inside a vault");
		return Optional.ofNullable(vaultDocumentRepository.streamable(path));
	}
}
