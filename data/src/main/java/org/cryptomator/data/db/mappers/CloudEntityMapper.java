package org.cryptomator.data.db.mappers;

import org.cryptomator.data.db.entities.CloudEntity;
import org.cryptomator.domain.BoxCloud;
import org.cryptomator.domain.Cloud;
import org.cryptomator.domain.CloudType;
import org.cryptomator.domain.DropboxCloud;
import org.cryptomator.domain.GoogleDriveCloud;
import org.cryptomator.domain.LocalStorageCloud;
import org.cryptomator.domain.OnedriveCloud;
import org.cryptomator.domain.PCloud;
import org.cryptomator.domain.ProtonDriveCloud;
import org.cryptomator.domain.S3Cloud;
import org.cryptomator.domain.S3Provider;
import org.cryptomator.domain.SharepointCloud;
import org.cryptomator.domain.WebDavCloud;
import org.cryptomator.domain.WebDavProvider;

import javax.inject.Inject;
import javax.inject.Singleton;

import static org.cryptomator.domain.BoxCloud.aBoxCloud;
import static org.cryptomator.domain.DropboxCloud.aDropboxCloud;
import static org.cryptomator.domain.GoogleDriveCloud.aGoogleDriveCloud;
import static org.cryptomator.domain.LocalStorageCloud.aLocalStorage;
import static org.cryptomator.domain.OnedriveCloud.aOnedriveCloud;
import static org.cryptomator.domain.PCloud.aPCloud;
import static org.cryptomator.domain.ProtonDriveCloud.aProtonDriveCloud;
import static org.cryptomator.domain.S3Cloud.aS3Cloud;
import static org.cryptomator.domain.SharepointCloud.aSharepointCloud;
import static org.cryptomator.domain.WebDavCloud.aWebDavCloudCloud;

@Singleton
public class CloudEntityMapper extends EntityMapper<CloudEntity, Cloud> {

	@Inject
	public CloudEntityMapper() {
	}

	@Override
	public Cloud fromEntity(CloudEntity entity) {
		CloudType type = CloudType.valueOf(entity.getType());
		switch (type) {
			case DROPBOX:
				return aDropboxCloud() //
						.withId(entity.getId()) //
						.withAccessToken(entity.getAccessToken()) //
						.withUsername(entity.getUsername()) //
						.build();
			case GOOGLE_DRIVE:
				return aGoogleDriveCloud() //
						.withId(entity.getId()) //
						.withUsername(entity.getUsername()) //
						.build();
			case LOCAL:
				return aLocalStorage() //
						.withId(entity.getId()) //
						.withRootUri(entity.getUrl()).build();
			case ONEDRIVE:
				return aOnedriveCloud() //
						.withId(entity.getId()) //
						.withAccessToken(entity.getAccessToken()) //
						.withUsername(entity.getUsername()) //
						.build();
			case SHAREPOINT:
				return aSharepointCloud() //
						.withId(entity.getId()) //
						.withAccessToken(entity.getAccessToken()) //
						.withUsername(entity.getUsername()) //
						.withSiteUrl(entity.getUrl()) //
						.withDriveId(entity.getSharepointDriveId()) //
						.withDriveName(entity.getSharepointDriveName()) //
						.build();
			case PCLOUD:
				return aPCloud() //
						.withId(entity.getId()) //
						.withUrl(entity.getUrl()) //
						.withAccessToken(entity.getAccessToken()) //
						.withUsername(entity.getUsername()) //
						.build();
			case BOX:
				return aBoxCloud() //
						.withId(entity.getId()) //
						.withUserId(entity.getUrl()) //
						.withUsername(entity.getUsername()) //
						.build();
			case PROTON_DRIVE:
				return aProtonDriveCloud() //
						.withId(entity.getId()) //
						.withUserId(entity.getUrl()) //
						.withUsername(entity.getUsername()) //
						.build();
			case S3:
				return aS3Cloud() //
						.withId(entity.getId()) //
						.withS3Endpoint(entity.getUrl()) //
						.withS3Region(entity.getS3Region()) //
						.withAccessKey(entity.getAccessToken()) //
						.withSecretKey(entity.getS3SecretKey()) //
						.withS3Bucket(entity.getS3Bucket()) //
						.withDisplayName(entity.getUsername()) //
						.withProvider(entity.getS3Provider() == null ? null : S3Provider.valueOf(entity.getS3Provider())) //
						.build();
			case WEBDAV:
				return aWebDavCloudCloud() //
						.withId(entity.getId()) //
						.withUrl(entity.getUrl()) //
						.withUsername(entity.getUsername()) //
						.withPassword(entity.getAccessToken()) //
						.withCertificate(entity.getWebdavCertificate()) //
						.withProvider(entity.getWebdavProvider() == null ? null : WebDavProvider.valueOf(entity.getWebdavProvider())) //
						.build();
			default:
				throw new IllegalStateException("Unhandled enum constant " + type);
		}
	}

	@Override
	public CloudEntity toEntity(Cloud domainObject) {
		CloudEntity result = new CloudEntity();
		result.setId(domainObject.id());
		result.setType(domainObject.type().name());
		switch (domainObject.type()) {
			case DROPBOX:
				result.setAccessToken(((DropboxCloud) domainObject).accessToken());
				result.setUsername(((DropboxCloud) domainObject).username());
				break;
			case GOOGLE_DRIVE:
				result.setUsername(((GoogleDriveCloud) domainObject).username());
				break;
			case LOCAL:
				result.setUrl(((LocalStorageCloud) domainObject).rootUri());
				break;
			case ONEDRIVE:
				result.setAccessToken(((OnedriveCloud) domainObject).accessToken());
				result.setUsername(((OnedriveCloud) domainObject).username());
				break;
			case SHAREPOINT:
				result.setAccessToken(((SharepointCloud) domainObject).accessToken());
				result.setUsername(((SharepointCloud) domainObject).username());
				result.setUrl(((SharepointCloud) domainObject).siteUrl());
				result.setSharepointDriveId(((SharepointCloud) domainObject).driveId());
				result.setSharepointDriveName(((SharepointCloud) domainObject).driveName());
				break;
			case PCLOUD:
				result.setAccessToken(((PCloud) domainObject).accessToken());
				result.setUrl(((PCloud) domainObject).url());
				result.setUsername(((PCloud) domainObject).username());
				break;
			case BOX:
				result.setUrl(((BoxCloud) domainObject).userId());
				result.setUsername(((BoxCloud) domainObject).username());
				break;
			case PROTON_DRIVE:
				result.setUrl(((ProtonDriveCloud) domainObject).userId());
				result.setUsername(((ProtonDriveCloud) domainObject).username());
				break;
			case S3:
				result.setUrl(((S3Cloud) domainObject).s3Endpoint());
				result.setS3Region(((S3Cloud) domainObject).s3Region());
				result.setAccessToken(((S3Cloud) domainObject).accessKey());
				result.setS3SecretKey(((S3Cloud) domainObject).secretKey());
				result.setS3Bucket(((S3Cloud) domainObject).s3Bucket());
				result.setUsername(((S3Cloud) domainObject).displayName());
				S3Provider s3Provider = ((S3Cloud) domainObject).provider();
				result.setS3Provider(s3Provider == null ? null : s3Provider.name());
				break;
			case WEBDAV:
				result.setAccessToken(((WebDavCloud) domainObject).password());
				result.setUrl(((WebDavCloud) domainObject).url());
				result.setUsername(((WebDavCloud) domainObject).username());
				result.setWebdavCertificate(((WebDavCloud) domainObject).certificate());
				WebDavProvider webDavProvider = ((WebDavCloud) domainObject).provider();
				result.setWebdavProvider(webDavProvider == null ? null : webDavProvider.name());
				break;
			default:
				throw new IllegalStateException("Unhandled enum constant " + domainObject.type());
		}
		return result;
	}

}
