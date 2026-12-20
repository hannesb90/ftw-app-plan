import Foundation
import Testing
@testable import FTWKit

/// A box that says which devices it reads and whether a plan waits.
@MainActor
private final class StartBox: DeviceSetupBox {
    var drivers: String?
    var plan = #"{"state":"on","site_meter":true,"devices":[]}"#
    private(set) var asked: [String] = []

    init(drivers: String?) { self.drivers = drivers }

    func call(_ method: APIMethod, _ path: String, body: JSON?) async throws -> JSON? {
        asked.append("\(method.rawValue) \(path)")
        func json(_ s: String) throws -> JSON { try JSON(parsing: Array(s.utf8)) }
        switch path {
        case "/api/drivers":
            guard let drivers else { throw BoxAPIError(code: "E_NO_ANSWER", help: "", status: nil) }
            return try json(drivers)
        case "/api/setup/plan": return try json(plan)
        case "/api/prices/zones": return try json(#"{"zones":[{"code":"SE3","country":"Sweden","name":"Sweden — Stockholm"}]}"#)
        default: return nil
        }
    }
}

/// Pairing ends at the home. What is left of its setup, the home asks for.
@Suite @MainActor struct HomeStartTests {
    static let waiting = #"{"state":"off","site_meter":true,"price_zone":"","fuse_a":0,"phases":3,"devices":[{"driver":"solis","name":"Solis hybrid","capacity_wh":0}]}"#

    @Test func aHomeWithoutDevicesAsksForThem() async {
        let box = StartBox(drivers: "{}")
        let start = HomeStartModel(box: box, owner: { true }, tick: {})
        #expect(!start.addsDevices && !start.turnsOnPlan)
        await start.load()
        #expect(start.addsDevices)
        #expect(!start.turnsOnPlan)
        // No device, no plan to ask about.
        #expect(box.asked == ["GET /api/drivers"])

        box.drivers = #"{"solis":{"Status":0,"TickCount":12}}"#
        await start.load()
        #expect(!start.addsDevices)
        #expect(start.devices == 1)
    }

    @Test func aBatteryThatWaitsForItsPlanIsOffered() async {
        let box = StartBox(drivers: #"{"solis":{"Status":0},"meter":{"Status":0}}"#)
        box.plan = Self.waiting
        let start = HomeStartModel(box: box, owner: { true }, tick: {})
        await start.load()
        #expect(start.devices == 2)
        #expect(start.turnsOnPlan)
        #expect(start.plan.batteries.map(\.name) == ["Solis hybrid"])

        // Turned on, from here or from the box's own page: no longer offered.
        box.plan = #"{"state":"on","site_meter":true,"devices":[{"driver":"solis","name":"Solis hybrid","capacity_wh":9600}]}"#
        await start.load()
        #expect(!start.turnsOnPlan)
        #expect(!start.plan.offered)
    }

    /// A box that does not answer leaves what is known as it is, and one
    /// that never answered is not taken to be empty.
    @Test func aBoxThatDoesNotAnswerIsNotTakenToBeEmpty() async {
        let box = StartBox(drivers: nil)
        let start = HomeStartModel(box: box, owner: { true }, tick: {})
        await start.load()
        #expect(start.devices == nil && !start.addsDevices)

        box.drivers = "{}"
        await start.load()
        #expect(start.addsDevices)
        box.drivers = nil
        await start.load()
        #expect(start.addsDevices)
        // An answer that is no list of devices says nothing either.
        box.drivers = "[]"
        await start.load()
        #expect(start.addsDevices)
    }

    @Test func onlyAnOwnerIsAsked() async {
        let box = StartBox(drivers: "{}")
        var owner = false
        let start = HomeStartModel(box: box, owner: { owner }, tick: {})
        await start.load()
        #expect(box.asked.isEmpty)
        #expect(!start.addsDevices)
        owner = true
        await start.load()
        #expect(start.addsDevices)
        owner = false
        await start.load()
        #expect(!start.addsDevices)
    }
}
