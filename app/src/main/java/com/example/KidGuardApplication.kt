package com.example

import android.app.Application
import com.example.data.local.DevicePreferencesStore
import com.example.data.local.KidGuardDatabase
import com.example.data.remote.KidGuardFirestoreRepository
import com.example.services.appmonitor.AppUsageAndInventoryManager
import com.example.services.devicepolicy.ManagedDeviceController
import com.example.services.notifications.KidGuardNotificationHelper
import com.google.firebase.firestore.FirebaseFirestore

class KidGuardApplication : Application() {

    val database: KidGuardDatabase by lazy { KidGuardDatabase.getInstance(this) }
    val preferencesStore: DevicePreferencesStore by lazy { DevicePreferencesStore(this) }
    val usageManager: AppUsageAndInventoryManager by lazy { AppUsageAndInventoryManager(this) }
    val managedDeviceController: ManagedDeviceController by lazy { ManagedDeviceController(this) }

    val firestoreDb: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(getString(R.string.firestore_database_id))
    }

    val firestoreRepository: KidGuardFirestoreRepository by lazy {
        KidGuardFirestoreRepository(firestoreDb)
    }

    override fun onCreate() {
        super.onCreate()
        KidGuardNotificationHelper.ensureChannels(this)
    }
}
