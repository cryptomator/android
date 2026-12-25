package org.cryptomator.presentation.intent;

import org.cryptomator.generator.Intent;
import org.cryptomator.generator.Optional;
import org.cryptomator.presentation.model.ProtonDriveCloudModel;
import org.cryptomator.presentation.ui.activity.ProtonDriveLoginActivity;

@Intent(ProtonDriveLoginActivity.class)
public interface ProtonDriveLoginIntent {

	@Optional
	ProtonDriveCloudModel protonDriveCloud();
}
