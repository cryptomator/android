package org.cryptomator.domain;

import org.jetbrains.annotations.NotNull;

public class ProtonDriveCloud implements Cloud {

	private final Long id;
	private final String userId;
	private final String username;

	private ProtonDriveCloud(Builder builder) {
		this.id = builder.id;
		this.userId = builder.userId;
		this.username = builder.username;
	}

	public static Builder aProtonDriveCloud() {
		return new Builder();
	}

	public static Builder aCopyOf(ProtonDriveCloud protonDriveCloud) {
		return new Builder() //
				.withId(protonDriveCloud.id()) //
				.withUserId(protonDriveCloud.userId()) //
				.withUsername(protonDriveCloud.username());
	}

	@Override
	public Long id() {
		return id;
	}

	/**
	 * Id of the Proton account, which unlike its login email can't change.
	 */
	public String userId() {
		return userId;
	}

	public String username() {
		return username;
	}

	@Override
	public CloudType type() {
		return CloudType.PROTON_DRIVE;
	}

	@Override
	public boolean configurationMatches(Cloud cloud) {
		return cloud instanceof ProtonDriveCloud && configurationMatches((ProtonDriveCloud) cloud);
	}

	private boolean configurationMatches(ProtonDriveCloud cloud) {
		return userId != null && userId.equals(cloud.userId);
	}

	@Override
	public boolean persistent() {
		return true;
	}

	@Override
	public boolean requiresNetwork() {
		return true;
	}

	@Override
	public boolean isReadOnly() {
		return false;
	}

	@NotNull
	@Override
	public String toString() {
		return "PROTON_DRIVE";
	}

	@Override
	public boolean equals(Object obj) {
		if (obj == null || getClass() != obj.getClass()) {
			return false;
		}
		if (obj == this) {
			return true;
		}
		return internalEquals((ProtonDriveCloud) obj);
	}

	@Override
	public int hashCode() {
		return id == null ? 0 : id.hashCode();
	}

	private boolean internalEquals(ProtonDriveCloud obj) {
		return id != null && id.equals(obj.id);
	}

	public static class Builder {

		private Long id;
		private String userId;
		private String username;

		private Builder() {
		}

		public Builder withId(Long id) {
			this.id = id;
			return this;
		}

		public Builder withUserId(String userId) {
			this.userId = userId;
			return this;
		}

		public Builder withUsername(String username) {
			this.username = username;
			return this;
		}

		public ProtonDriveCloud build() {
			return new ProtonDriveCloud(this);
		}

	}

}
