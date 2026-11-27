import Foundation

/// An error in a fixture or a run, with a message that names the sequence.
struct FixtureError: Error, CustomStringConvertible {
  let description: String
  init(_ description: String) { self.description = description }
}

func require(_ condition: Bool, _ message: @autoclosure () -> String) throws {
  if !condition { throw FixtureError(message()) }
}

/// The package's test-fixtures folder, found from this file's path.
let fixturesDirectory: URL = {
  var url = URL(fileURLWithPath: #filePath)
  // Tests/RNAppAuthCoreTests/FlowFixture.swift → native-tests/swift → the package root.
  for _ in 0..<5 { url.deleteLastPathComponent() }
  return url.appendingPathComponent("test-fixtures")
}()

func loadFixtureJSON(_ name: String) throws -> Any {
  let data = try Data(contentsOf: fixturesDirectory.appendingPathComponent(name))
  return try JSONSerialization.jsonObject(with: data)
}

/// A JSON value as a string the way the Kotlin runner's `asString` reads it: strings as they are,
/// booleans as `true` or `false`.
func fixtureString(_ value: Any) -> String? {
  if let string = value as? String { return string }
  if let number = value as? NSNumber, CFGetTypeID(number) == CFBooleanGetTypeID() {
    return number.boolValue ? "true" : "false"
  }
  return nil
}

/// One event of a sequence: its name and parameters, checked against the fixture's vocabulary.
struct FlowEvent: CustomStringConvertible {
  let name: String
  var params: [String: String] = [:]

  var description: String { params.isEmpty ? name : "\(name)\(params.sorted { $0.key < $1.key })" }
}

typealias FixtureSequence = [String: Any]

extension Dictionary where Key == String, Value == Any {
  var id: String { self["id"] as? String ?? "?" }
}

/// test-fixtures/flow-sequences.json, read strictly: unknown sequence keys, events, parameters,
/// values, expectations or platforms fail.
struct FlowFixture {
  static let sequenceKeys: Set<String> = ["id", "platforms", "invariants", "events", "expect"]
  static let platforms: Set<String> = ["android", "ios"]

  /// Parameters per event; an empty set means any string (OAuth error codes).
  static let params: [String: [String: Set<String>]] = {
    let launch: Set<String> = ["current", "previous"]
    let start: [String: Set<String>] = [
      "flow": ["authorize", "logout"],
      "skipCodeExchange": ["true", "false"],
      "issRequired": ["true", "false"],
      "discovery": ["ok", "error"],
      "discoveryPending": ["true", "false"],
    ]
    return [
      "start": start,
      "startAgain": start,
      "presented": [:],
      "presentFailed": ["reason": ["browserNotFound", "sessionStartFailed"]],
      "redirect": ["state": ["match", "mismatch", "absent"], "error": [], "iss": ["match", "mismatch", "absent"], "launch": launch],
      "userCancel": ["launch": launch],
      "appReturned": [:],
      "cancel": [:],
      "resultCode": ["code": ["verificationFailed", "verificationTimedOut", "unknown"], "launch": launch],
      "exchange": ["result": ["ok", "error"], "code": []],
      "processDeath": [:],
      "resume": [:],
      "concurrentRefresh": [:],
      "lateEvent": [:],
      "reload": [:],
      "discovered": [:],
    ]
  }()

  static let knownExpectations: Set<String> = [
    "settled", "earlierSettled", "secondStart", "exchanges", "ignored", "resume", "cancelReturned", "exchangeOptionsUnchanged", "finalState",
  ]

  let states: [String]
  let eventNames: Set<String>
  let expectationKeys: Set<String>
  let sequences: [FixtureSequence]
  let randomized: [String: Any]

  init(root: [String: Any]) throws {
    try require(
      Set(root.keys) == ["version", "description", "states", "events", "expect", "sequences", "randomized"],
      "Unexpected top-level keys \(root.keys.sorted())")
    try require(root["version"] as? Int == 1, "Unknown fixture version \(root["version"] ?? "nil")")
    guard let states = root["states"] as? [String], let events = root["events"] as? [String: Any],
      let expect = root["expect"] as? [String: Any], let sequences = root["sequences"] as? [FixtureSequence],
      let randomized = root["randomized"] as? [String: Any]
    else { throw FixtureError("Malformed flow-sequences.json") }
    self.states = states
    eventNames = Set(events.keys)
    expectationKeys = Set(expect.keys)
    self.sequences = sequences
    self.randomized = randomized
  }

  static func load() throws -> FlowFixture {
    guard let root = try loadFixtureJSON("flow-sequences.json") as? [String: Any] else {
      throw FixtureError("flow-sequences.json is not an object")
    }
    return try FlowFixture(root: root)
  }

  /// The platforms a sequence runs on: its `platforms` list, or every platform when it has none.
  func platforms(_ sequence: FixtureSequence) throws -> Set<String> {
    let unknown = Set(sequence.keys).subtracting(Self.sequenceKeys)
    try require(unknown.isEmpty, "Unknown sequence keys \(unknown.sorted()) in \(sequence.id)")
    guard let listed = sequence["platforms"] else { return Self.platforms }
    guard let names = listed as? [String], !names.isEmpty else {
      throw FixtureError("platforms must be a non-empty list of names in \(sequence.id)")
    }
    for name in names {
      try require(Self.platforms.contains(name), "Unknown platform \(name) in \(sequence.id)")
    }
    return Set(names)
  }

  func events(_ sequence: FixtureSequence) throws -> [FlowEvent] {
    guard let elements = sequence["events"] as? [Any] else { throw FixtureError("No events in \(sequence.id)") }
    return try elements.map { element in
      let event: FlowEvent
      if let name = element as? String {
        event = FlowEvent(name: name)
      } else if let object = element as? [String: Any], object.count == 1, let (name, value) = object.first,
        let values = value as? [String: Any]
      {
        var params: [String: String] = [:]
        for (key, raw) in values {
          guard let string = fixtureString(raw) else {
            throw FixtureError("Parameter \(name).\(key) is not a string or boolean in \(sequence.id)")
          }
          params[key] = string
        }
        event = FlowEvent(name: name, params: params)
      } else {
        throw FixtureError("Malformed event \(element) in \(sequence.id)")
      }
      try require(eventNames.contains(event.name), "Unknown event \(event.name) in \(sequence.id)")
      guard let allowed = Self.params[event.name] else { throw FixtureError("Unknown event \(event.name)") }
      for (key, value) in event.params {
        guard let values = allowed[key] else {
          throw FixtureError("Unknown parameter \(event.name).\(key) in \(sequence.id)")
        }
        try require(values.isEmpty || values.contains(value), "Unknown value \(event.name).\(key)=\(value) in \(sequence.id)")
      }
      return event
    }
  }

  func expectations(_ sequence: FixtureSequence) throws -> [String: Any] {
    guard let expect = sequence["expect"] as? [String: Any] else { throw FixtureError("No expect in \(sequence.id)") }
    for key in expect.keys {
      try require(
        expectationKeys.contains(key) && Self.knownExpectations.contains(key), "Unknown expectation \(key) in \(sequence.id)")
    }
    return expect
  }
}
