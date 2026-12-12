package com.ttsstudio.ftopforge.forensics;

import java.util.Set;

public final class ForensicsListenerFilter {

    private ForensicsListenerFilter() {}

    public static final class Result {
        public final boolean shouldRecord;
        public final boolean isMember;
        public Result(boolean shouldRecord, boolean isMember) {
            this.shouldRecord = shouldRecord;
            this.isMember = isMember;
        }
    }

    public static Result decide(String material, String playerFactionId, String territoryFactionId,
                                Set<String> whitelist, boolean nonMembersOnly) {
        if (territoryFactionId == null) return new Result(false, false);
        if (!whitelist.contains(material)) return new Result(false, false);
        boolean member = playerFactionId != null && playerFactionId.equals(territoryFactionId);
        if (nonMembersOnly && member) return new Result(false, member);
        return new Result(true, member);
    }
}
