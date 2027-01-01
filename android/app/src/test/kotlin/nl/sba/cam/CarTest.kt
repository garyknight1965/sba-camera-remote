package nl.sba.cam

import android.app.Application
import androidx.car.app.model.GridTemplate
import androidx.car.app.testing.TestCarContext
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Builds the Android Auto screen with Google's own library, which refuses anything that isn't allowed in a car. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CarTest {
    private fun screen() = CarScreen(TestCarContext.createCarContext(ApplicationProvider.getApplicationContext<Application>()))
    private fun tiles(t: Any) = (t as GridTemplate).singleList!!.items.size

    @Test fun nothingRunning() = assertEquals(2, tiles(screen().onGetTemplate()))

    @Test fun notificationHasButtonsInTheCar() {
        val c = ApplicationProvider.getApplicationContext<Application>()
        fun buttons(logging: Boolean) = CarCard.of(logging, logging, 1, listOf(Cam("a", "Hero 13", false, true, logging, 50))).let {
            androidx.car.app.notification.CarAppExtender(CarCard.notice(c, "car", it.title, it.text, false, it).build()) }
        assertEquals(listOf("REC"), buttons(false).actions.map { it.title.toString() })
        assertEquals(listOf("STOP", "GOOD BIT"), buttons(true).actions.map { it.title.toString() })
        assertTrue(androidx.car.app.notification.CarAppExtender.isExtended(CarCard.notice(c, "car", "SBA Cam", "Hero 13 stopped", true, null).build()))
    }

    @Test fun recordingWithManyCameras() {
        val cams = (1..7).map { Cam("$it", "Camera $it", false, true, true, 50) }
        assertEquals(6, tiles(screen().build(CarView.of(true, true, true, 3, cams))))
    }
}
