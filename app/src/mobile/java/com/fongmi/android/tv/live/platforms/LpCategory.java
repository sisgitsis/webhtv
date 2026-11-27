package com.fongmi.android.tv.live.platforms;

import java.util.ArrayList;
import java.util.List;

/**
 * Mirrors pure_live's LiveCategory (lib/core/models/live_category.dart).
 */
public class LpCategory {

    public String id;
    public String name;
    public List<LpArea> children = new ArrayList<>();

    public LpCategory() {
    }

    public LpCategory(String id, String name) {
        this.id = id;
        this.name = name;
    }
}
