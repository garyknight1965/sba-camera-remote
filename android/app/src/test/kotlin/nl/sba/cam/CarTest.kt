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

    @Test fun recordingWithManyCameras() {
        val cams = (1..7).map { Cam("$it", "Camera $it", false, true, true, 50) }
        assertEquals(6, tiles(screen().build(CarView.of(true, true, true, 3, cams))))
    }
}
