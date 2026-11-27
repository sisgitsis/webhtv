package com.fongmi.android.tv.live.platforms;

/**
 * Mirrors pure_live's LiveArea (lib/core/models/live_area.dart): a leaf
 * category inside an {@link LpCategory}.
 */
public class LpArea {

    public String areaId;
    public String areaName;
    /** Parent category id (pure_live: areaType). */
    public String areaType;
    public String areaPic;
    public String platform;
    /** Parent category name (pure_live: typeName). */
    public String typeName;
    /** Adapter payload slot (pure_live: shortName; YY stores its pageInfo JSON here). */
    public String shortName;

    public LpArea() {
    }

    public LpArea(String areaId, String areaName, String areaType, String areaPic, String platform, String typeName) {
        this.areaId = areaId;
        this.areaName = areaName;
        this.areaType = areaType;
        this.areaPic = areaPic;
        this.platform = platform;
        this.typeName = typeName;
    }
}
