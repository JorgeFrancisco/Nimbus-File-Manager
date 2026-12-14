package br.com.jorgemelo.nimbusfilemanager.backup.infrastructure.web;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Path;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ui.ExtendedModelMap;

import br.com.jorgemelo.nimbusfilemanager.backup.application.BackupFolderResolver;
import br.com.jorgemelo.nimbusfilemanager.backup.application.CatalogBackupAsyncRunner;
import br.com.jorgemelo.nimbusfilemanager.backup.application.CatalogBackupService;
import br.com.jorgemelo.nimbusfilemanager.backup.application.RestoreNotice;
import br.com.jorgemelo.nimbusfilemanager.execution.application.InventoryRunningState;

class BackupSettingsModelTest {

	private final BackupFolderResolver folderResolver = mock(BackupFolderResolver.class);
	private final CatalogBackupAsyncRunner asyncRunner = mock(CatalogBackupAsyncRunner.class);
	private final InventoryRunningState inventoryRunningState = mock(InventoryRunningState.class);

	private final BackupSettingsModel model = new BackupSettingsModel(mock(CatalogBackupService.class),
			folderResolver, asyncRunner, new RestoreNotice(), inventoryRunningState);

	/**
	 * A restore replaces the catalog an inventory writes to, so it waits for the
	 * inventory as much as for another backup.
	 */
	@Test
	void offersTheRestoreOnlyWhileNeitherABackupNorAnInventoryRuns(@TempDir Path folder) {
		when(folderResolver.folder()).thenReturn(folder);

		ExtendedModelMap idle = new ExtendedModelMap();
		ExtendedModelMap inventory = new ExtendedModelMap();
		ExtendedModelMap backup = new ExtendedModelMap();

		model.addTo(idle, null);

		when(inventoryRunningState.isRunning()).thenReturn(true);

		model.addTo(inventory, null);

		when(inventoryRunningState.isRunning()).thenReturn(false);
		when(asyncRunner.isRunning()).thenReturn(true);

		model.addTo(backup, null);

		Assertions.assertThat(idle).containsEntry("backupCanRestore", true);
		Assertions.assertThat(inventory).containsEntry("backupCanRestore", false);
		Assertions.assertThat(backup).containsEntry("backupCanRestore", false);
	}
}