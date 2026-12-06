package io.github.jcrabapple.hermesinbox.di

import android.content.Context
import io.github.jcrabapple.hermesinbox.database.InboxDatabase
import io.github.jcrabapple.hermesinbox.security.AndroidKeystoreCredentialStore
import io.github.jcrabapple.hermesinbox.security.PushKeyManager
import io.github.jcrabapple.hermesinbox.sync.InboxWorkerFactory
import io.github.jcrabapple.hermesinbox.sync.SyncCoordinator
import kotlinx.coroutines.CoroutineScope

class AppContainer(
    context: Context,
    appScope: CoroutineScope,
    val database: InboxDatabase = InboxDatabase.create(context),
    val credentialStore: AndroidKeystoreCredentialStore = AndroidKeystoreCredentialStore(context, appScope),
    val pushKeyManager: PushKeyManager = PushKeyManager(context),
) {
    val syncCoordinator: SyncCoordinator = SyncCoordinator(
        context = context.applicationContext,
        database = database,
        credentialStore = credentialStore,
        pushKeyManager = pushKeyManager,
        scope = appScope,
    )
    val workerFactory: InboxWorkerFactory = InboxWorkerFactory(syncCoordinator)
}
