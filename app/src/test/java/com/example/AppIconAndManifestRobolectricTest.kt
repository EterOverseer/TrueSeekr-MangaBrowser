package com.example

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppIconAndManifestRobolectricTest {

    @Test
    fun `manifest declares valid icon and roundIcon`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appInfo = context.packageManager.getApplicationInfo(context.packageName, 0)
        assertTrue("android:icon should be set", appInfo.icon != 0)
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue("AndroidManifest.xml must declare android:icon", manifest.contains("""android:icon="@mipmap/ic_launcher""""))
        assertTrue("AndroidManifest.xml must declare android:roundIcon", manifest.contains("""android:roundIcon="@mipmap/ic_launcher_round""""))
    }

    @Test
    fun `adaptive foreground stays strictly within 66dp safe zone`() {
        val fgXml = File("src/main/res/drawable/ic_launcher_foreground.xml")
        assertTrue("ic_launcher_foreground.xml must exist", fgXml.exists())
        val content = fgXml.readText()
        assertTrue(content.contains("trueseekr_launcher_fg"))
        val widthMatch = Regex("""android:width="(\d+)dp"""").find(content)
        val heightMatch = Regex("""android:height="(\d+)dp"""").find(content)
        assertNotNull(widthMatch)
        assertNotNull(heightMatch)
        val widthDp = widthMatch!!.groupValues[1].toInt()
        val heightDp = heightMatch!!.groupValues[1].toInt()
        assertTrue("Adaptive foreground width ($widthDp dp) must be <= 66dp", widthDp <= 66)
        assertTrue("Adaptive foreground height ($heightDp dp) must be <= 66dp", heightDp <= 66)
    }

    @Test
    fun `adaptive foreground png has transparent corners`() {
        val fgFile = File("src/main/res/drawable/trueseekr_launcher_fg.png")
        assertTrue("trueseekr_launcher_fg.png must exist", fgFile.exists())
        val bmp = BitmapFactory.decodeFile(fgFile.absolutePath)
        assertNotNull(bmp)
        assertEquals(0, Color.alpha(bmp.getPixel(0, 0)))
        assertEquals(255, Color.alpha(bmp.getPixel(bmp.width / 2, bmp.height / 2)))
    }

    @Test
    fun `all 5 density mipmap icons exist with exact sizes and transparent round corners`() {
        val expected = mapOf(
            "mdpi" to 48,
            "hdpi" to 72,
            "xhdpi" to 96,
            "xxhdpi" to 144,
            "xxxhdpi" to 192,
        )
        expected.forEach { (density, size) ->
            val square = File("src/main/res/mipmap-$density/ic_launcher.png")
            val round = File("src/main/res/mipmap-$density/ic_launcher_round.png")
            assertTrue("$density ic_launcher.png missing", square.exists())
            assertTrue("$density ic_launcher_round.png missing", round.exists())

            val sqBmp = BitmapFactory.decodeFile(square.absolutePath)
            assertEquals(size, sqBmp.width)
            assertEquals(size, sqBmp.height)

            val rdBmp = BitmapFactory.decodeFile(round.absolutePath)
            assertEquals(size, rdBmp.width)
            assertEquals(size, rdBmp.height)
            assertEquals("$density round icon corner must be transparent", 0, Color.alpha(rdBmp.getPixel(0, 0)))
        }
    }
}
