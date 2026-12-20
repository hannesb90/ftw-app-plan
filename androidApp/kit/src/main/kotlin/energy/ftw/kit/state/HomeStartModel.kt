package energy.ftw.kit.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import energy.ftw.wire.protocol.ApiMethod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.JsonObject

/**
 * What a home's owner has left to do before FTW shows and runs it: add its
 * devices, then turn on the plan. Pairing ends at the home, also for a new
 * box, which has no device yet: the home asks for them, and Settings has
 * the same two doors whenever a device is new.
 *
 * The box says both (srcfl/ftw): `GET /api/drivers` names each device it
 * reads, and `/api/setup/plan` whether a plan waits to be turned on. Only
 * an owner can do either, so only an owner is asked.
 *
 * The twin of HomeStartModel.swift. [owner] says whether this phone may
 * set the home up at all.
 */
public class HomeStartModel(
    private val box: DeviceSetupBox,
    private val owner: () -> Boolean,
    scope: CoroutineScope,
    tick: suspend () -> Unit,
    /** The phone's country in English, for [plan]. */
    country: String = "",
) {
    /** A home's own: its box, its owner's scope, and a tick on its clock. */
    public constructor(site: SiteModel, country: String) : this(
        site.asDeviceSetupBox(),
        { !site.isDemo && site.canConfigure && site.hasPassthrough },
        site.scope,
        { site.scheduler.pause(DeviceSetupModel.LOOK_TICK_MS) },
        country,
    )

    /** How many devices the box reads. Null until it has said. */
    public var devices: Int? by mutableStateOf(null)
        private set

    /** Turning on the plan, where there is one to turn on. */
    public val plan: PlanSetupModel = PlanSetupModel(box, scope, tick, country)

    /** The home has no device to show: the owner adds the first. */
    public val addsDevices: Boolean get() = devices == 0

    /** The home's battery waits for its plan. */
    public val turnsOnPlan: Boolean get() = (devices ?: 0) > 0 && plan.offered && !plan.isOn

    /**
     * Asks the box what it reads, and whether a plan waits. A box that does
     * not answer leaves what is known as it is: the home never asks for
     * devices on a guess.
     */
    public suspend fun load() {
        if (!owner()) {
            devices = null
            return
        }
        val read = try {
            box.call(ApiMethod.GET, "/api/drivers", null) as? JsonObject
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return
        devices = read.size
        if (read.isNotEmpty()) plan.load()
    }
}
