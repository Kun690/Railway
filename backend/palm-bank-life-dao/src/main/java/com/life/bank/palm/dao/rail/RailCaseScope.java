package com.life.bank.palm.dao.rail;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** Scope of a synchronous community request, established after checking session membership. */
@Getter
@RequiredArgsConstructor
public final class RailCaseScope {
    private static final ThreadLocal<RailCaseScope> CURRENT = new ThreadLocal<>();
    private final int project;
    private final int section;
    private final int actor;

    public static RailCaseScope current() { return CURRENT.get(); }
    public static void open(RailCaseScope scope) { CURRENT.set(scope); }
    public static void clear() { CURRENT.remove(); }

    public static String projectPrefix() {
        RailCaseScope scope = current();
        return scope == null ? "" : "rail:" + scope.project + ":";
    }

    public static String selectionPrefix() {
        RailCaseScope scope = current();
        return scope == null ? "" : projectPrefix() + scope.section + ":";
    }
}
