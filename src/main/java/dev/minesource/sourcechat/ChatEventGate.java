package dev.minesource.sourcechat;

import java.util.concurrent.Callable;

/**
 * Serializes main-thread event mutations with async timeout/cancellation.
 *
 * A main-thread action holds this monitor for the complete event mutation. If the
 * asynchronous listener times out while that action is running, cancel() waits for the
 * action to finish before closing the gate. Queued actions arriving after closure are
 * skipped. Thus the listener never returns while a previously scheduled action can still
 * mutate the event later.
 */
final class ChatEventGate {

    private boolean closed;

    synchronized <T> T run(Callable<T> action, boolean closeAfter) throws Exception {
        if (closed) return null;
        T result = action.call();
        if (closeAfter) closed = true;
        return result;
    }

    synchronized boolean cancel(Runnable cancelEvent) {
        if (closed) return false;
        closed = true;
        cancelEvent.run();
        return true;
    }

    synchronized void close() {
        closed = true;
    }

    synchronized boolean isClosed() {
        return closed;
    }

    static boolean deadlineExceeded(long deadlineNanos) {
        return System.nanoTime() - deadlineNanos >= 0L;
    }
}
