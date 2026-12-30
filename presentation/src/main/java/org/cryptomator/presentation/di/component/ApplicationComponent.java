package org.cryptomator.presentation.di.component;

import android.content.Context;

import org.cryptomator.data.cloud.crypto.CryptorsModule;
import org.cryptomator.data.db.CryptomatorDatabase;
import org.cryptomator.data.db.DatabaseModule;
import org.cryptomator.data.documents.DocumentContentCache;
import org.cryptomator.data.documents.DocumentMetadataCache;
import org.cryptomator.data.documents.DocumentsModule;
import org.cryptomator.data.documents.ThumbnailGenerator;
import org.cryptomator.data.documents.ThumbnailStore;
import org.cryptomator.data.documents.VaultDocumentEvents;
import org.cryptomator.data.repository.RepositoryModule;
import org.cryptomator.data.util.NetworkConnectionCheck;
import org.cryptomator.domain.executor.PostExecutionThread;
import org.cryptomator.domain.executor.ThreadExecutor;
import org.cryptomator.domain.repository.BoxRepository;
import org.cryptomator.domain.repository.CloudContentRepository;
import org.cryptomator.domain.repository.CloudRepository;
import org.cryptomator.domain.repository.HubRepository;
import org.cryptomator.domain.repository.ProtonDriveRepository;
import org.cryptomator.domain.repository.SharepointRepository;
import org.cryptomator.domain.repository.UpdateCheckRepository;
import org.cryptomator.domain.repository.VaultDocumentRepository;
import org.cryptomator.domain.repository.VaultRepository;
import org.cryptomator.presentation.di.module.ApplicationModule;
import org.cryptomator.presentation.di.module.ThreadModule;
import org.cryptomator.presentation.service.ProductPricesCache;
import org.cryptomator.presentation.util.ContentResolverUtil;
import org.cryptomator.presentation.util.ExternalEditingSteps;
import org.cryptomator.presentation.util.FileUtil;
import org.cryptomator.presentation.util.HubAuthRedirects;

import javax.inject.Singleton;

import dagger.Component;

@Singleton
@Component(modules = {ApplicationModule.class, ThreadModule.class, DatabaseModule.class, RepositoryModule.class, CryptorsModule.class, DocumentsModule.class})
public interface ApplicationComponent {

	Context context();

	ThreadExecutor threadExecutor();

	PostExecutionThread postExecutionThread();

	VaultRepository vaultRepository();

	CloudContentRepository cloudContentRepository();

	CloudRepository cloudRepository();

	HubRepository hubRepository();

	SharepointRepository sharepointRepository();

	BoxRepository boxRepository();

	ProtonDriveRepository protonDriveRepository();

	UpdateCheckRepository updateCheckRepository();

	CryptomatorDatabase cryptomatorDatabase();

	VaultDocumentRepository vaultDocumentRepository();

	VaultDocumentEvents vaultDocumentEvents();

	DocumentMetadataCache documentMetadataCache();

	DocumentContentCache documentContentCache();

	ThumbnailStore thumbnailStore();

	ThumbnailGenerator thumbnailGenerator();

	FileUtil fileUtil();

	ContentResolverUtil contentResolverUtil();

	NetworkConnectionCheck networkConnectionCheck();

	ProductPricesCache productPricesCache();

	HubAuthRedirects hubAuthRedirects();

	ExternalEditingSteps externalEditingSteps();

}
