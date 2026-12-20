package com.archvizon.constant;

import java.util.List;

public final class Roles {
    private Roles() {}

    public static final String FIRM_OWNER = "FIRM_OWNER";
    public static final String VISUALIZATION_ARTIST = "VISUALIZATION_ARTIST";
    public static final String PROJECT_MANAGER = "PROJECT_MANAGER";
    public static final String ADMIN = "ADMIN";

    public static final List<String> ALL_ROLES = List.of(
        FIRM_OWNER,
        VISUALIZATION_ARTIST,
        PROJECT_MANAGER,
        ADMIN
    );
}
