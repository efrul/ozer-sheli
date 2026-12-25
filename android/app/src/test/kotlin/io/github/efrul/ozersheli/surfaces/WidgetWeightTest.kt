package io.github.efrul.ozersheli.surfaces

import android.appwidget.AppWidgetHostView
import android.os.Looper
import android.os.Parcel
import android.view.View
import android.view.ViewGroup
import android.widget.RemoteViews
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.compose
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.screenshots.WidgetShots
import io.github.efrul.ozersheli.screenshots.WidgetShotsApp
import io.github.efrul.ozersheli.widgets.WidgetIntents
import io.github.efrul.ozersheli.widgets.config.WidgetKind
import io.github.efrul.ozersheli.widgets.config.WidgetSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import io.github.efrul.ozersheli.widgets.R as WidgetR

/**
 * What a widget sends to the launcher is small enough to arrive. All the updates on their way to a launcher share half a
 * megabyte, and when one does not fit the launcher gets no more of them until it starts again: "חודש" alone took more
 * than that on Android 9 (each update is sent there twice, for a phone held upright and on its side), and never showed.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [28, 36], application = WidgetShotsApp::class)
class WidgetWeightTest {
    private val app: WidgetShotsApp get() = ApplicationProvider.getApplicationContext()

    @Before
    fun seed() = WidgetShots.seed(app.graph)

    @Test
    fun everyWidgetFitsInAnUpdate() {
        val heavy = WidgetKind.entries.associateWith { weight(views(it)) }.filterValues { it > MOST }
        assertEquals("bytes, of at most $MOST", emptyMap<WidgetKind, Int>(), heavy)
    }

    /** The days are views of our own, not Glance's, so what Glance does for its views is checked here for them. */
    @Test
    fun aDayOfTheMonthSaysWhatItHasAndOpensTheCalendarOnIt() {
        WidgetShots.monthBasis(app, "GREGORIAN")
        val host = AppWidgetHostView(app)
        host.addView(views(WidgetKind.MONTH).apply(app, host))
        val days = host.all().filter { it.id == WidgetR.id.month_day }
        assertEquals("whole weeks", 0, days.size % 7)
        val shown = days.filter { it.visibility == View.VISIBLE }
        assertEquals("only this month's", 31, shown.size)
        assertEquals("each says its own day", 31, shown.map { it.contentDescription.toString() }.toSet().size)

        val meeting = shown[LocalDate.of(2026, 12, 16).dayOfMonth - 1]
        meeting.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val opened = shadowOf(app).nextStartedActivity
        assertNotNull(opened)
        assertEquals(LocalDate.of(2026, 12, 16), WidgetIntents.dateOf(opened))
    }

    private fun views(kind: WidgetKind): RemoteViews = runBlocking {
        kind.widget().compose(app, size = DpSize(380.dp, 380.dp), state = WidgetSettings().toPreferences())
    }

    private fun weight(views: RemoteViews): Int {
        val parcel = Parcel.obtain()
        views.writeToParcel(parcel, 0)
        return parcel.dataSize().also { parcel.recycle() }
    }

    private fun View.all(): List<View> =
        listOf(this) + if (this is ViewGroup) (0 until childCount).flatMap { getChildAt(it).all() } else emptyList()

    private companion object {
        /** Twice this, for both ways of holding the phone, leaves room for the updates of the other widgets. */
        const val MOST = 100_000
    }
}
