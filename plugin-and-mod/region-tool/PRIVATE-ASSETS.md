# Private code (not in this repo)

| Path | Why it's private |
|---|---|
| `regiontool-common/src/main/java/com/pintland/regiontool/common/geom/WgRules.java` | A line-for-line port of WorldGuard's region `contains` checks (`ProtectedPolygonalRegion.contains`, 7.0.16), which is GPL-3.0. This repo carries no licensed third-party code. |

`WgRules` has two static methods that `Footprint`, `Shape` and three server tests call:

```java
public final class WgRules {
    /** Is column (x, z) inside the cuboid [minX..maxX] x [minZ..maxZ], inclusive, as WorldGuard decides it? */
    public static boolean cuboidContains(int minX, int minZ, int maxX, int maxZ, int x, int z);

    /** Is column (targetX, targetZ) inside the polygon pts (bounding box min/max), exactly as WorldGuard decides it? */
    public static boolean polygonContains(List<Col> pts, int minX, int minZ, int maxX, int maxZ, int targetX, int targetZ);
}
```

**The project does not compile without it.** Copy the file back in from the owner's private copy, or write
an original implementation with the same signatures. `WgRulesMatchWorldGuardTest` checks any implementation
against the real WorldGuard.
