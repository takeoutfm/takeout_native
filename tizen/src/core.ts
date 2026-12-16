// The shared core, run in a Web Worker (shared/src/jsMain/.../tizen/CoreWorker.kt): calls and
// watches by message, JSON text both ways, as the Linux app's C API.

import { useEffect, useState } from "preact/hooks";

/** Why a call failed (the bridge's CallError). */
export interface CallError {
  kind: "unknown" | "cancelled" | "http" | "network" | "argument" | "failed";
  message: string;
  status: number;
}

export function isCallError(e: unknown): e is CallError {
  return typeof e === "object" && e !== null && "kind" in e;
}

interface Pending {
  resolve: (value: unknown) => void;
  reject: (error: CallError) => void;
}

class Core {
  private readonly worker = new Worker("core/takeout-core.js");
  private next = 1;
  private readonly pending = new Map<number, Pending>();
  private readonly watchers = new Map<number, (value: unknown) => void>();
  readonly started: Promise<void>;

  constructor() {
    let ready: () => void = () => {};
    let failed: (e: Error) => void = () => {};
    this.started = new Promise((resolve, reject) => {
      ready = resolve;
      failed = reject;
    });
    this.worker.onmessage = (e: MessageEvent) => {
      const m = e.data;
      switch (m.type) {
        case "reply": {
          const p = this.pending.get(m.id);
          this.pending.delete(m.id);
          if (!p) return;
          if (m.error) p.reject(JSON.parse(m.error));
          else p.resolve(m.result == null ? null : JSON.parse(m.result));
          break;
        }
        case "value":
          this.watchers.get(m.id)?.(JSON.parse(m.value));
          break;
        case "ready":
          ready();
          break;
        case "failed":
          failed(new Error(m.error));
          break;
      }
    };
    this.worker.onerror = (e) => failed(new Error(e.message));
    void wasmBytes().then((wasm) => {
      this.worker.postMessage({ type: "start", userAgent: userAgent(), wasm });
    });
  }

  call<T>(name: string, args?: object): Promise<T> {
    const id = this.next++;
    return new Promise<T>((resolve, reject) => {
      this.pending.set(id, { resolve: resolve as (v: unknown) => void, reject });
      this.worker.postMessage({ type: "call", id, name, args: args ? JSON.stringify(args) : null });
    });
  }

  /** [onValue] now and on every change, until the returned function is called. */
  watch<T>(name: string, onValue: (value: T) => void): () => void {
    const id = this.next++;
    this.watchers.set(id, onValue as (v: unknown) => void);
    this.worker.postMessage({ type: "watch", id, name });
    return () => {
      this.watchers.delete(id);
      this.worker.postMessage({ type: "unwatch", id });
    };
  }

  /** Saves the database now: the page is being hidden (Art Mode stops scripts). */
  flush() {
    this.worker.postMessage({ type: "flush" });
  }
}

/** sql.js's module, read here: a worker's own load of a file:// URL isn't assumed to work. */
function wasmBytes(): Promise<Uint8Array | null> {
  return new Promise((resolve) => {
    const xhr = new XMLHttpRequest();
    xhr.open("GET", "core/sql-wasm.wasm");
    xhr.responseType = "arraybuffer";
    xhr.onload = () => resolve(xhr.response ? new Uint8Array(xhr.response as ArrayBuffer) : null);
    xhr.onerror = () => resolve(null);
    xhr.send();
  });
}

function userAgent(): string {
  const tizen = /Tizen ([\d.]+)/.exec(navigator.userAgent)?.[1];
  return tizen ? `TakeoutFM Samsung TV (Tizen ${tizen})` : "TakeoutFM Samsung TV (browser)";
}

export const core = new Core();

/** A watched value of the core; undefined until the first one arrives. */
export function useWatch<T>(name: string): T | undefined {
  const [value, setValue] = useState<T | undefined>(undefined);
  useEffect(() => core.watch<T>(name, setValue), [name]);
  return value;
}

/** A call's result, made again when [deps] change: loading, a value, or why it failed. */
export function useCall<T>(name: string, args?: object, deps: unknown[] = []): {
  value?: T;
  error?: CallError;
  loading: boolean;
} {
  const [state, setState] = useState<{ value?: T; error?: CallError; loading: boolean }>({ loading: true });
  useEffect(() => {
    let live = true;
    setState((s) => ({ ...s, loading: true }));
    core.call<T>(name, args).then(
      (value) => live && setState({ value, loading: false }),
      (error: CallError) => live && setState({ error, loading: false }),
    );
    return () => {
      live = false;
    };
  }, deps);
  return state;
}
