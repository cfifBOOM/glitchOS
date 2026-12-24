package app.contouros.home;

/** Persistent identity and size in small square grid cells. */
final class TileSpec {
    static final String PRESENCE="presence", BATTERY="battery", ALARM="alarm", STORAGE="storage", NETWORK="network", APP="app", WIDGET="widget", APPWIDGET="appwidget";
    static final int SMALL=1, MEDIUM=2, WIDE=3, LARGE=4, STRIP=5;
    final String kind, component, label;
    final int span;
    TileSpec(String kind,String component,String label,int size) {
        this.kind=kind;this.component=component==null?"":component;this.label=label==null?"":label;
        // Keep schema 2 identifiers 1..4 stable, including legacy 4x2 and 4x4.
        span=(size>=SMALL && size<=LARGE) || (size==STRIP && supportsStrip()) ? size : MEDIUM;
    }
    boolean supportsStrip(){return APP.equals(kind)||ALARM.equals(kind);}
    int columns(){return span==SMALL?1:(span==MEDIUM||span==STRIP)?2:4;}
    int rows(){return span==SMALL||span==STRIP?1:span==LARGE?4:2;}
    String key(){
        if (APP.equals(kind)) return APP+":"+component;
        if (WIDGET.equals(kind)) return WIDGET+":"+component;
        if (APPWIDGET.equals(kind)) return APPWIDGET+":"+component;
        return kind;
    }
    TileSpec resized(){
        int next = span==SMALL && supportsStrip() ? STRIP
                : span==STRIP ? MEDIUM : span==LARGE ? SMALL : span+1;
        return new TileSpec(kind,component,label,next);
    }

    // Only canonical system clients have a custom glyph. Never match translated labels.
    static int contourSlot(String component) {
        int slash = component == null ? -1 : component.indexOf('/');
        if (slash < 1) return -1;
        switch (component.substring(0, slash)) {
            case "com.android.dialer": return 0;
            case "com.android.messaging": return 1;
            case "org.lineageos.aperture": return 2;
            case "org.lineageos.glimpse": return 3;
            case "org.lineageos.eleven": return 4;
            case "com.android.deskclock": return 5;
            case "org.lineageos.jelly": return 6;
            case "com.android.settings": return 7;
            default: return -1;
        }
    }

    static int firstSize(int slot) {
        switch (slot) {
            case 0: case 7: return STRIP;
            case 1: case 4: return MEDIUM;
            default: return SMALL;
        }
    }
    static boolean knownKind(String kind){
        return PRESENCE.equals(kind)||BATTERY.equals(kind)||ALARM.equals(kind)||STORAGE.equals(kind)
                ||NETWORK.equals(kind)||APP.equals(kind)||WIDGET.equals(kind)||APPWIDGET.equals(kind);
    }
}
