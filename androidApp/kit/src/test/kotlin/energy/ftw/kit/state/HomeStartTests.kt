package energy.ftw.kit.state

import energy.ftw.wire.protocol.ApiMethod
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A box that says which devices it reads and whether a plan waits. */
private class StartBox(var drivers: String?) : DeviceSetupBox {
    var plan = """{"state":"on","site_meter":true,"devices":[]}"""
    val asked = mutableListOf<String>()

    override suspend fun call(method: ApiMethod, path: String, body: JsonElement?): JsonElement? {
        asked += "${method.raw} $path"
        return when (path) {
            "/api/drivers" -> Json.parseToJsonElement(drivers ?: throw BoxApiError("E_NO_ANSWER", "", null))
            "/api/setup/plan" -> Json.parseToJsonElement(plan)
            "/api/prices/zones" -> Json.parseToJsonElement("""{"zones":[{"code":"SE3","country":"Sweden","name":"Sweden — Stockholm"}]}""")
            else -> null
        }
    }
}

/** Pairing ends at the home. What is left of its setup, the home asks for. The twin of HomeStartTests.swift. */
class HomeStartTests {
    private val waiting = """{"state":"off","site_meter":true,"price_zone":"","fuse_a":0,"phases":3,
        "devices":[{"driver":"solis","name":"Solis hybrid","capacity_wh":0}]}"""

    @Test
    fun aHomeWithoutDevicesAsksForThem() = runTest {
        val box = StartBox("{}")
        val start = HomeStartModel(box, { true }, this, {})
        assertFalse(start.addsDevices)
        assertFalse(start.turnsOnPlan)
        start.load()
        assertTrue(start.addsDevices)
        assertFalse(start.turnsOnPlan)
        // No device, no plan to ask about.
        assertEquals(listOf("GET /api/drivers"), box.asked)

        box.drivers = """{"solis":{"Status":0,"TickCount":12}}"""
        start.load()
        assertFalse(start.addsDevices)
        assertEquals(1, start.devices)
    }

    @Test
    fun aBatteryThatWaitsForItsPlanIsOffered() = runTest {
        val box = StartBox("""{"solis":{"Status":0},"meter":{"Status":0}}""")
        box.plan = waiting
        val start = HomeStartModel(box, { true }, this, {})
        start.load()
        assertEquals(2, start.devices)
        assertTrue(start.turnsOnPlan)
        assertEquals(listOf("Solis hybrid"), start.plan.batteries.map { it.name })

        // Turned on, from here or from the box's own page: no longer offered.
        box.plan = """{"state":"on","site_meter":true,"devices":[{"driver":"solis","name":"Solis hybrid","capacity_wh":9600}]}"""
        start.load()
        assertFalse(start.turnsOnPlan)
        assertFalse(start.plan.offered)
    }

    /** A box that does not answer leaves what is known as it is, and one that never answered is not taken to be empty. */
    @Test
    fun aBoxThatDoesNotAnswerIsNotTakenToBeEmpty() = runTest {
        val box = StartBox(null)
        val start = HomeStartModel(box, { true }, this, {})
        start.load()
        assertNull(start.devices)
        assertFalse(start.addsDevices)

        box.drivers = "{}"
        start.load()
        assertTrue(start.addsDevices)
        box.drivers = null
        start.load()
        assertTrue(start.addsDevices)
        // An answer that is no list of devices says nothing either.
        box.drivers = "[]"
        start.load()
        assertTrue(start.addsDevices)
    }

    @Test
    fun onlyAnOwnerIsAsked() = runTest {
        val box = StartBox("{}")
        var owner = false
        val start = HomeStartModel(box, { owner }, this, {})
        start.load()
        assertTrue(box.asked.isEmpty())
        assertFalse(start.addsDevices)
        owner = true
        start.load()
        assertTrue(start.addsDevices)
        owner = false
        start.load()
        assertFalse(start.addsDevices)
    }
}
