package io.github.efrul.ozersheli.actions

import io.github.efrul.ozersheli.data.action.Switch
import io.github.efrul.ozersheli.data.action.SwitchState
import io.github.efrul.ozersheli.platform.SwitchStates
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The plans of switches (ADR-0019), and the live state their tiles show. */
class ActionPlansTest {
    @Test
    fun `a known state gives the direction, an unknown one lets the tool switch it over`() {
        val off = ActionPlans.toggle(Switch.TORCH, on = true, label = "פנס").steps.single()
        assertEquals("torch.set", off.call)
        assertEquals(JsonPrimitive("off"), off.args["state"])

        assertEquals("torch.toggle", ActionPlans.toggle(Switch.TORCH, on = null, label = "פנס").steps.single().call)

        val wifi = ActionPlans.toggle(Switch.WIFI, on = false, label = "וויפי").steps.single()
        assertEquals("setting.switch", wifi.call)
        assertEquals(mapOf("setting" to JsonPrimitive("wifi"), "state" to JsonPrimitive("on")), wifi.args)

        val bluetooth = ActionPlans.toggle(Switch.BLUETOOTH, on = null, label = "בלוטות׳")
        assertEquals("setting.toggle", bluetooth.steps.single().call)
        assertEquals("בלוטות׳", bluetooth.source?.utterance)
    }

    @Test
    fun `a plan that does not read is no plan`() {
        assertNull(ActionPlans.parse("{\"ir\": \"ozer-plan/9\"}"))
    }

    @Test
    fun `the state says whether a tap switches it or opens its settings`() = runTest {
        var root = false
        val torch = MutableStateFlow(false)
        val switches = SwitchStates { setting -> if (setting == "wifi") true else null }
        val states = ActionStates(switches, torchOn = { torch.value }, torchChanges = torch, direct = { root })

        assertEquals(SwitchState(on = false), states.read(Switch.TORCH))
        assertEquals(SwitchState(on = true, opensSettings = true), states.read(Switch.WIFI))
        assertEquals(SwitchState(on = null, opensSettings = true), states.read(Switch.BLUETOOTH))
        root = true
        assertEquals(SwitchState(on = true), states.read(Switch.WIFI))

        torch.value = true
        val now = states.observe(flowOf(Unit)).first()
        assertEquals(SwitchState(on = true), now[Switch.TORCH])
    }
}
