package com.hayv.vpn

import android.app.Application
import com.hayv.vpn.data.preferences.SettingsDataStore
import com.hayv.vpn.data.repository.VpnRepository

class HayvApplication : Application() {
    lateinit var settingsStore: SettingsDataStore
        private set

    lateinit var vpnRepository: VpnRepository
        private set

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsDataStore(this)
        vpnRepository = VpnRepository(settingsStore)
    }
}
