package com.geoauto.app.widget

import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import kotlinx.coroutines.CoroutineScope
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File

// File.renameTo cannot replace an existing preferences file on Windows.
// Keep real protobuf persistence and use Okio's atomic move on the host JVM.
internal fun widgetTestDataStore(scope: CoroutineScope, file: File) =
    PreferenceDataStoreFactory.create(
        storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file.toOkioPath() },
        scope = scope,
    )
