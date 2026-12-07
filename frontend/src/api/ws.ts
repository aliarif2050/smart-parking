import { Client, type IMessage, type StompSubscription } from '@stomp/stompjs';
import { readCookie } from './client';

export type WsStatus = 'Connected' | 'Reconnecting' | 'Disconnected';

type MessageHandler<T> = (payload: T) => void;
type StatusListener = (status: WsStatus) => void;

interface TopicSubscription {
  handlers: Set<MessageHandler<unknown>>;
  stompSub: StompSubscription | null;
}

function buildBrokerUrl(): string {
  if (typeof window === 'undefined') {
    return 'ws://localhost:8080/ws';
  }
  const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
  return `${protocol}//${window.location.host}/ws`;
}

class StompWsClient {
  private client: Client | null = null;
  private status: WsStatus = 'Disconnected';
  private shouldConnect = false;
  private readonly statusListeners = new Set<StatusListener>();
  private readonly topics = new Map<string, TopicSubscription>();

  getStatus(): WsStatus {
    return this.status;
  }

  onStatusChange(listener: StatusListener): () => void {
    this.statusListeners.add(listener);
    listener(this.status);
    return () => {
      this.statusListeners.delete(listener);
    };
  }

  private setStatus(next: WsStatus): void {
    if (this.status === next) return;
    this.status = next;
    for (const listener of this.statusListeners) {
      listener(next);
    }
  }

  connect(): void {
    this.shouldConnect = true;
    if (this.client?.active) {
      return;
    }

    this.setStatus('Reconnecting');
    const client = new Client({
      brokerURL: buildBrokerUrl(),
      reconnectDelay: 2500,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
      beforeConnect: () => {
        const xsrf = readCookie('XSRF-TOKEN');
        client.connectHeaders = xsrf ? { 'X-XSRF-TOKEN': xsrf } : {};
      },
      onConnect: () => {
        if (!this.shouldConnect) return;
        this.setStatus('Connected');
        this.resubscribeAll();
      },
      onDisconnect: () => {
        if (this.shouldConnect) {
          this.setStatus('Reconnecting');
        } else {
          this.setStatus('Disconnected');
        }
      },
      onWebSocketClose: () => {
        this.clearStompHandles();
        if (this.shouldConnect) {
          this.setStatus('Reconnecting');
        } else {
          this.setStatus('Disconnected');
        }
      },
      onWebSocketError: () => {
        if (this.shouldConnect) {
          this.setStatus('Reconnecting');
        }
      },
      onStompError: () => {
        if (this.shouldConnect) {
          this.setStatus('Reconnecting');
        }
      },
    });

    this.client = client;
    client.activate();
  }

  disconnect(): void {
    this.shouldConnect = false;
    this.clearStompHandles();
    const activeClient = this.client;
    this.client = null;
    this.setStatus('Disconnected');
    if (activeClient) {
      void activeClient.deactivate();
    }
  }

  subscribe<T>(destination: string, handler: MessageHandler<T>): () => void {
    let entry = this.topics.get(destination);
    if (!entry) {
      entry = {
        handlers: new Set(),
        stompSub: null,
      };
      this.topics.set(destination, entry);
    }
    const typedHandler = handler as MessageHandler<unknown>;
    entry.handlers.add(typedHandler);

    if (this.client?.connected && !entry.stompSub) {
      entry.stompSub = this.attachStompSubscription(destination, entry);
    }

    return () => {
      const current = this.topics.get(destination);
      if (!current) return;
      current.handlers.delete(typedHandler);
      if (current.handlers.size === 0) {
        try {
          current.stompSub?.unsubscribe();
        } catch {
          // ignore cleanup errors if socket already closed
        }
        this.topics.delete(destination);
      }
    };
  }

  private resubscribeAll(): void {
    if (!this.client?.connected) return;
    for (const [destination, entry] of this.topics.entries()) {
      if (entry.handlers.size > 0 && !entry.stompSub) {
        entry.stompSub = this.attachStompSubscription(destination, entry);
      }
    }
  }

  private attachStompSubscription(
    destination: string,
    entry: TopicSubscription
  ): StompSubscription | null {
    if (!this.client?.connected) return null;
    return this.client.subscribe(destination, (frame: IMessage) => {
      try {
        const parsed = JSON.parse(frame.body) as unknown;
        for (const cb of entry.handlers) {
          cb(parsed);
        }
      } catch {
        // Ignore malformed frame payload rather than crashing live UI
      }
    });
  }

  private clearStompHandles(): void {
    for (const entry of this.topics.values()) {
      entry.stompSub = null;
    }
  }
}

export const wsClient = new StompWsClient();
