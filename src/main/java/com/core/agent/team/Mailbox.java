package com.core.agent.team;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Thread-safe mailbox for inter-agent message delivery.
 */
public class Mailbox {

    private final BlockingQueue<TeamMessage> queue = new LinkedBlockingQueue<>();

    public void deliver(TeamMessage msg) {
        queue.add(msg);
    }

    public TeamMessage poll(long timeoutMs) {
        try {
            return queue.poll(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    public TeamMessage take() throws InterruptedException {
        return queue.take();
    }

    public List<TeamMessage> drainAll() {
        List<TeamMessage> all = new ArrayList<>();
        queue.drainTo(all);
        return all;
    }

    public boolean isEmpty() {
        return queue.isEmpty();
    }

    public int size() {
        return queue.size();
    }
}
