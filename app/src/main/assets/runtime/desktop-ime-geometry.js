// Publish logical client geometry without exposing window titles or text.
let active = null;
function report() {
    const rect = active && active.clientGeometry;
    const values = rect ? [active.pid, rect.x, rect.y, rect.width, rect.height] : [0, 0, 0, 0, 0];
    callDBus("dev.asl.DesktopGeometry", "/dev/asl/DesktopGeometry", "dev.asl.DesktopGeometry",
             "Changed", ...values.map(Math.round));
}
function activated(window) {
    if (active) active.clientGeometryChanged.disconnect(report);
    active = window;
    if (active) active.clientGeometryChanged.connect(report);
    report();
}
workspace.windowActivated.connect(activated);
activated(workspace.activeWindow);
