package com.djchany.iptv

import android.view.View
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import org.junit.Rule
import org.junit.Test

/** Capturas del diseño en celular, tablet y TV para revisarlo sin un equipo. */
class DesignPreviewTest {

    private val tv = DeviceConfig.PIXEL_5.copy(
        screenWidth = 1920, screenHeight = 1080, xdpi = 320, ydpi = 320,
        density = Density.XHIGH, orientation = ScreenOrientation.LANDSCAPE, softButtons = false,
    )
    private val tablet = DeviceConfig.PIXEL_5.copy(
        screenWidth = 2560, screenHeight = 1600, xdpi = 320, ydpi = 320,
        density = Density.XHIGH, orientation = ScreenOrientation.LANDSCAPE, softButtons = false,
    )
    private val phone = DeviceConfig.PIXEL_5

    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = tv, theme = "Theme.DJChany", maxPercentDifference = 100.0)

    private fun shot(layout: Int, device: DeviceConfig, fill: (View) -> Unit = {}) {
        paparazzi.unsafeUpdateConfig(deviceConfig = device)
        val root = paparazzi.inflate<View>(layout)
        fill(root)
        paparazzi.snapshot(root)
    }

    private fun recommend(id: Int): (View) -> Unit = { it.findViewById<View>(id).visibility = View.VISIBLE }

    @Test fun mode_phone() = shot(R.layout.activity_mode, phone, recommend(R.id.tvRecMobile))
    @Test fun mode_tablet() = shot(R.layout.activity_mode, tablet, recommend(R.id.tvRecTablet))
    @Test fun mode_tv() = shot(R.layout.activity_mode, tv, recommend(R.id.tvRecTv))

    @Test fun home_phone() = shot(R.layout.activity_home, phone)
    @Test fun home_tablet() = shot(R.layout.activity_home, tablet)
    @Test fun home_tv() = shot(R.layout.activity_home, tv)

    @Test fun login_phone() = shot(R.layout.activity_login, phone)
    @Test fun login_tablet() = shot(R.layout.activity_login, tablet)

    @Test fun activation_phone() = shot(R.layout.activity_activation, phone)
    @Test fun activation_tablet() = shot(R.layout.activity_activation, tablet)

    @Test fun live_phone() = shot(R.layout.activity_live, phone)
    @Test fun live_tablet() = shot(R.layout.activity_live, tablet)

    @Test fun browse_phone() = shot(R.layout.activity_browse, phone)
    @Test fun browse_tablet() = shot(R.layout.activity_browse, tablet)

    @Test fun vod_phone() = shot(R.layout.activity_vod_detail, phone)
    @Test fun settings_phone() = shot(R.layout.activity_settings, phone)
}
