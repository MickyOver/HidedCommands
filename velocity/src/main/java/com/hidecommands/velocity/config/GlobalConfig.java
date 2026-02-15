package com.hidecommands.velocity.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class GlobalConfig {

    private String groupSource;
    private List<String> adminPermissions;
    private List<String> cycleOrder;
    private String nonCompanionDefaultGroup;
    private boolean reconnectBounceEnabled;
    private String reconnectBounceStageServer;

    public GlobalConfig() {
        this.groupSource = "admin";
        this.adminPermissions = new ArrayList<>();
        this.adminPermissions.add("hidecommands.admin");
        this.cycleOrder = new ArrayList<>();
        this.cycleOrder.add("none");
        this.cycleOrder.add("all");
        this.cycleOrder.add("admin+");
        this.nonCompanionDefaultGroup = "all";
        this.reconnectBounceEnabled = false;
        this.reconnectBounceStageServer = "lobby";
    }

    public String getGroupSource() {
        return groupSource;
    }

    public void setGroupSource(String groupSource) {
        if (groupSource == null || groupSource.isBlank()) {
            this.groupSource = "admin";
            return;
        }

        String normalized = groupSource.trim().toLowerCase(Locale.ROOT);
        if ("minecraft".equals(normalized) || "luckperms".equals(normalized)) {
            this.groupSource = "admin";
            return;
        }
        this.groupSource = normalized;
    }

    public List<String> getMinecraftAdminPermissions() {
        return Collections.unmodifiableList(adminPermissions);
    }

    public void setMinecraftAdminPermissions(List<String> minecraftAdminPermissions) {
        this.adminPermissions = new ArrayList<>();
        if (minecraftAdminPermissions != null) {
            for (String permission : minecraftAdminPermissions) {
                if (permission == null) {
                    continue;
                }
                String normalized = permission.trim();
                if (!normalized.isEmpty()) {
                    this.adminPermissions.add(normalized);
                }
            }
        }
        if (this.adminPermissions.isEmpty()) {
            this.adminPermissions.add("hidecommands.admin");
        }
    }

    public List<String> getCycleOrder() {
        return Collections.unmodifiableList(cycleOrder);
    }

    public void setCycleOrder(List<String> cycleOrder) {
        List<String> normalized = new ArrayList<>();
        if (cycleOrder != null) {
            for (String value : cycleOrder) {
                String group = normalizeGroup(value);
                if (group != null && !normalized.contains(group)) {
                    normalized.add(group);
                }
            }
        }

        if (!normalized.contains("none")) {
            normalized.add("none");
        }
        if (!normalized.contains("all")) {
            normalized.add("all");
        }
        if (!normalized.contains("admin+")) {
            normalized.add("admin+");
        }

        this.cycleOrder = normalized;
    }

    @Deprecated
    public String getNonPaperDefaultGroup() {
        return nonCompanionDefaultGroup;
    }

    @Deprecated
    public void setNonPaperDefaultGroup(String nonCompanionDefaultGroup) {
        String normalized = normalizeGroup(nonCompanionDefaultGroup);
        this.nonCompanionDefaultGroup = normalized == null ? "all" : normalized;
    }

    public String getNonCompanionDefaultGroup() {
        return nonCompanionDefaultGroup;
    }

    public void setNonCompanionDefaultGroup(String nonCompanionDefaultGroup) {
        String normalized = normalizeGroup(nonCompanionDefaultGroup);
        this.nonCompanionDefaultGroup = normalized == null ? "all" : normalized;
    }

    public boolean isReconnectBounceEnabled() {
        return reconnectBounceEnabled;
    }

    public void setReconnectBounceEnabled(boolean reconnectBounceEnabled) {
        this.reconnectBounceEnabled = reconnectBounceEnabled;
    }

    public String getReconnectBounceStageServer() {
        return reconnectBounceStageServer;
    }

    public void setReconnectBounceStageServer(String reconnectBounceStageServer) {
        if (reconnectBounceStageServer == null || reconnectBounceStageServer.isBlank()) {
            this.reconnectBounceStageServer = "";
            return;
        }
        this.reconnectBounceStageServer = reconnectBounceStageServer.trim();
    }

    private String normalizeGroup(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if ("admin".equals(normalized)) {
            return "admin+";
        }
        if ("none".equals(normalized) || "all".equals(normalized) || "admin+".equals(normalized)) {
            return normalized;
        }
        return null;
    }
}
