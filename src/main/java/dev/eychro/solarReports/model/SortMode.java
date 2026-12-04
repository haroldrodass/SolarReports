package dev.eychro.solarReports.model;

public enum SortMode {
    NEWEST,
    OLDEST,
    PRIORITY,
    MOST_24H;

    public SortMode next() {
        SortMode[] vals = values();
        return vals[(this.ordinal() + 1) % vals.length];
    }
}
