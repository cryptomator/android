package org.cryptomator.domain.usecases.cloud;

import org.cryptomator.domain.CloudFolder;
import org.cryptomator.domain.VaultPath;
import org.cryptomator.domain.exception.BackendException;
import org.cryptomator.domain.exception.CancellationException;
import org.cryptomator.domain.exception.CloudNodeAlreadyExistsException;
import org.cryptomator.domain.exception.IllegalFileNameException;
import org.cryptomator.domain.repository.VaultDocumentImport;
import org.cryptomator.domain.repository.VaultDocumentRepository;
import org.cryptomator.domain.usecases.ProgressAware;
import org.cryptomator.domain.usecases.cloud.FolderUploadSource.Entry;
import org.cryptomator.generator.Parameter;
import org.cryptomator.generator.UseCase;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@UseCase
class UploadFolder {

	private final VaultDocumentRepository repository;
	private final CloudFolder parent;
	private final FolderUploadSource source;

	private volatile boolean cancelled;
	private volatile VaultDocumentImport runningImport;

	UploadFolder(VaultDocumentRepository repository, @Parameter CloudFolder parent, @Parameter FolderUploadSource source) {
		this.repository = repository;
		this.parent = parent;
		this.source = source;
	}

	public void onCancel() {
		cancelled = true;
		source.cancel();
		VaultDocumentImport running = runningImport;
		if (running != null) {
			running.cancel();
		}
	}

	public void execute(ProgressAware<FolderUploadState> progress) throws BackendException {
		try {
			upload(scan(), progress);
		} catch (BackendException | RuntimeException e) {
			if (cancelled) {
				throw new CancellationException(e);
			}
			throw e;
		}
	}

	/**
	 * List the entire source before creating anything. This also keeps a newly created destination from becoming
	 * part of the selection. Only metadata is held here, file content is opened one file at a time.
	 */
	private List<Item> scan() throws BackendException {
		checkCancelled();
		Entry root = source.root();
		validate(root);
		if (!root.isFolder()) {
			throw new IllegalFileNameException();
		}
		List<Item> items = new ArrayList<>();
		items.add(new Item(null, root));
		Set<String> visited = new HashSet<>();
		for (int i = 0; i < items.size(); i++) {
			checkCancelled();
			Entry folder = items.get(i).entry();
			if (!folder.isFolder()) {
				continue;
			}
			if (!visited.add(folder.getId())) {
				throw new IllegalFileNameException();
			}
			Set<String> names = new HashSet<>();
			for (Entry child : source.children(folder.getId())) {
				checkCancelled();
				validate(child);
				if (!names.add(child.getName())) {
					throw new CloudNodeAlreadyExistsException(child.getName());
				}
				items.add(new Item(folder.getId(), child));
			}
		}
		return items;
	}

	private void validate(Entry entry) throws IllegalFileNameException {
		String name = entry.getName();
		if (name.trim().isEmpty() || name.equals(".") || name.equals("..") || name.contains("/") || name.contains("\\") || name.indexOf(0) >= 0) {
			throw new IllegalFileNameException();
		}
	}

	private void upload(List<Item> items, ProgressAware<FolderUploadState> progress) throws BackendException {
		Map<String, VaultPath> destinations = new HashMap<>();
		destinations.put(null, Objects.requireNonNull(repository.currentPathOf(parent)));
		int completed = 0;
		for (Item item : items) {
			checkCancelled();
			Entry entry = item.entry();
			VaultPath target = Objects.requireNonNull(destinations.get(item.parentId()));
			FolderUploadState state = entry.isFolder() ? FolderUploadState.CREATING_FOLDER : FolderUploadState.UPLOADING_FILE;
			progress.onProgress(Progress.progress(state).between(0).and(items.size()).withValue(completed));
			checkCancelled();
			if (entry.isFolder()) {
				// Use the actual path returned by the repository, including any cloud-side conflict rename.
				VaultPath created = repository.createFolder(target, entry.getName(), false).await().getPath();
				destinations.put(entry.getId(), created);
			} else {
				importFile(target, entry);
			}
			completed++;
			if (completed == items.size()) {
				progress.onProgress(Progress.completed(state));
			}
		}
	}

	private void importFile(VaultPath target, Entry entry) throws BackendException {
		DataSource data = CancelAwareDataSource.wrap(source.data(entry.getId()), () -> cancelled);
		VaultDocumentImport upload = repository.importFile(target, entry.getName(), data, false, false, false, ProgressAware.NO_OP_PROGRESS_AWARE_UPLOAD);
		runningImport = upload;
		try {
			if (cancelled) {
				upload.cancel();
			}
			upload.await();
		} finally {
			runningImport = null;
		}
	}

	private void checkCancelled() {
		if (cancelled) {
			throw new CancellationException();
		}
	}

	private record Item(String parentId, Entry entry) {
	}
}
