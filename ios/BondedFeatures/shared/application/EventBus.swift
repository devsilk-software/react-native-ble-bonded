import Foundation

/// The in-process bus features publish domain events on (decision A2). The composition root creates one;
/// a feature that reacts subscribes with `events()`. Publishing with nobody subscribed costs almost nothing.
///
/// Subscribing, unsubscribing and publishing all go, in the order they happen, through one stream that a single
/// task hands out, so a feature can subscribe synchronously, as when it's built, without missing what follows.
public final class EventBus: Sendable {
  private enum Message: Sendable {
    case subscribe(UUID, AsyncStream<DomainEvent>.Continuation)
    case unsubscribe(UUID)
    case publish(DomainEvent)
  }

  private let inbox: AsyncStream<Message>.Continuation

  public init() {
    let (messages, inbox) = AsyncStream<Message>.makeStream()
    self.inbox = inbox
    Task {
      var subscribers: [UUID: AsyncStream<DomainEvent>.Continuation] = [:]
      for await message in messages {
        switch message {
        case let .subscribe(id, subscriber): subscribers[id] = subscriber
        case let .unsubscribe(id): subscribers[id] = nil
        case let .publish(event): subscribers.values.forEach { $0.yield(event) }
        }
      }
    }
  }

  deinit {
    inbox.finish()
  }

  public func publish(_ event: DomainEvent) async {
    inbox.yield(.publish(event))
  }

  /// Every event published from the moment this returns.
  public func events() -> AsyncStream<DomainEvent> {
    let (stream, continuation) = AsyncStream<DomainEvent>.makeStream()
    let id = UUID()
    let inbox = self.inbox
    continuation.onTermination = { _ in
      inbox.yield(.unsubscribe(id))
    }
    inbox.yield(.subscribe(id, continuation))
    return stream
  }
}
