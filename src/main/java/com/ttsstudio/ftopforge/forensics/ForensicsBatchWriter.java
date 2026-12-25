package com.ttsstudio.ftopforge.forensics;

import com.ttsstudio.sdk.db.DbLine;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class ForensicsBatchWriter {

    private final ConcurrentLinkedDeque<ForensicsEvent> queue = new ConcurrentLinkedDeque<>();
    private final ForensicsDao dao;
    private final int batchSize;
    private final int maxQueue;
    private final Logger log;

    public ForensicsBatchWriter(ForensicsDao dao, int batchSize, int maxQueue, Logger log) {
        this.dao = dao;
        this.batchSize = batchSize;
        this.maxQueue = maxQueue;
        this.log = log;
    }

    public void enqueue(ForensicsEvent e) {
        queue.offer(e);
        boolean overflowed = false;
        while (queue.size() > maxQueue) {
            queue.pollFirst();
            overflowed = true;
        }
        if (overflowed) {
            log.warning("forensics queue overflow, oldest events discarded");
        }
    }

    public void tryFlush() {
        if (queue.isEmpty()) return;
        List<ForensicsEvent> batch = new ArrayList<>(batchSize);
        for (int i = 0; i < batchSize; i++) {
            ForensicsEvent e = queue.pollFirst();
            if (e == null) break;
            batch.add(e);
        }
        if (batch.isEmpty()) return;
        try {
            dao.insertBatch(batch);
        } catch (SQLException ex) {
            if (DbLine.lost(ex)) {
                for (int i = batch.size() - 1; i >= 0; i--) queue.offerFirst(batch.get(i));
                return;
            }
            log.log(Level.WARNING, "forensics flush failed; events lost", ex);
        }
    }

    public int queueSize() { return queue.size(); }
}
