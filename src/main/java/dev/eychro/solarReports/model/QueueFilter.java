package dev.eychro.solarReports.model;

public enum QueueFilter {
    QUEUE,       // Active queue: OPEN, WAITING, IN_PROGRESS
    OPEN,
    WAITING,
    IN_PROGRESS,
    DONE,
    ARCHIVED,
    ALL;

    public QueueFilter next() {
        QueueFilter[] vals = values();
        return vals[(this.ordinal() + 1) % vals.length];
    }
}
