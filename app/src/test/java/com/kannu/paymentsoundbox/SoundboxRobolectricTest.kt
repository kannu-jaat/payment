package com.kannu.paymentsoundbox

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SoundboxRobolectricTest {

    @Test
    fun `app name matches Kannu Payment Soundbox`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Kannu Payment Soundbox", context.getString(R.string.app_name))
    }

    @Test
    fun `app manifest requests ZERO internet or network permissions`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val requested = info.requestedPermissions?.toSet().orEmpty()
        assertFalse("INTERNET permission must NOT be requested", requested.contains(Manifest.permission.INTERNET))
        assertFalse(
            "ACCESS_NETWORK_STATE permission must NOT be requested",
            requested.contains(Manifest.permission.ACCESS_NETWORK_STATE),
        )
    }
}
