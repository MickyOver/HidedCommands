package com.hidecommands.velocity.permissions;

import com.velocitypowered.api.proxy.Player;
import org.slf4j.Logger;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public final class LuckPermsBridge {

    private final Logger logger;
    private Object luckPerms;
    private String availabilityReason;

    public LuckPermsBridge(Logger logger) {
        this.logger = logger;
        this.availabilityReason = "not-initialized";
        refresh();
    }

    public void refresh() {
        try {
            Class<?> providerClass = Class.forName("net.luckperms.api.LuckPermsProvider");
            this.luckPerms = invokeStatic(providerClass, "get");
            this.availabilityReason = "available";
        } catch (Exception exception) {
            this.luckPerms = null;
            String message = asString(exception.getMessage());
            if (message.isBlank()) {
                this.availabilityReason = exception.getClass().getSimpleName();
            } else {
                this.availabilityReason = exception.getClass().getSimpleName() + ": " + message;
            }
        }
    }

    public boolean isAvailable() {
        return luckPerms != null;
    }

    public String getAvailabilityReason() {
        return availabilityReason;
    }

    public Set<String> getAvailableGroups(String backendName) {
        if (luckPerms == null) {
            return Collections.emptySet();
        }

        Set<String> groups = new LinkedHashSet<>();
        try {
            Object groupManager = invoke(luckPerms, "getGroupManager");
            for (Object group : asIterable(invoke(groupManager, "getLoadedGroups"))) {
                if (isGroupAllowedForBackend(group, backendName)) {
                    groups.add(asString(invoke(group, "getName")).toLowerCase(Locale.ROOT));
                }
            }
        } catch (Exception ignored) {
            return Collections.emptySet();
        }

        return groups;
    }

    public boolean playerInGroup(Player player, String groupName) {
        return checkPlayerInGroup(player, groupName).matches();
    }

    public GroupCheckResult checkPlayerInGroup(Player player, String groupName) {
        if (luckPerms == null) {
            return new GroupCheckResult(false, "luckperms-not-available", Collections.emptySet());
        }
        if (groupName == null || groupName.isBlank()) {
            return new GroupCheckResult(false, "empty-group", Collections.emptySet());
        }

        String normalizedGroup = groupName.trim().toLowerCase(Locale.ROOT);
        try {
            Set<String> groups = getPlayerGroups(player);
            if (groups.isEmpty()) {
                return new GroupCheckResult(false, "player-has-no-loaded-groups", groups);
            }
            if (groups.contains(normalizedGroup)) {
                return new GroupCheckResult(true, "player-in-group", groups);
            }
            return new GroupCheckResult(false, "group-not-present", groups);
        } catch (Exception ignored) {
            return new GroupCheckResult(false, "group-check-exception", Collections.emptySet());
        }
    }

    public Set<String> getPlayerGroups(Player player) {
        if (luckPerms == null) {
            return Collections.emptySet();
        }

        try {
            Object userManager = invoke(luckPerms, "getUserManager");
            Object user = invoke(userManager, "getUser", player.getUniqueId());
            if (user == null) {
                return Collections.emptySet();
            }

            Object queryOptions = resolveQueryOptions(player);
            Set<String> groups = new LinkedHashSet<>();
            for (Object inheritedGroup : asIterable(invoke(user, "getInheritedGroups", queryOptions))) {
                String group = asString(invoke(inheritedGroup, "getName")).toLowerCase(Locale.ROOT);
                if (!group.isBlank()) {
                    groups.add(group);
                }
            }

            String primaryGroup = asString(invoke(user, "getPrimaryGroup")).toLowerCase(Locale.ROOT);
            if (!primaryGroup.isBlank()) {
                groups.add(primaryGroup);
            }
            return groups;
        } catch (Exception ignored) {
            return Collections.emptySet();
        }
    }

    private boolean isGroupAllowedForBackend(Object group, String backendName) {
        boolean hasServerContext = false;
        boolean matchesBackend = false;

        for (Object node : asIterable(invoke(group, "getNodes"))) {
            Object contexts = invoke(node, "getContexts");
            Set<String> serverValues = toLowercaseSet(asIterable(invoke(contexts, "getValues", "server")));
            if (serverValues.isEmpty()) {
                continue;
            }

            hasServerContext = true;
            if (serverValues.contains("global") || serverValues.contains(backendName.toLowerCase(Locale.ROOT))) {
                matchesBackend = true;
                break;
            }
        }

        return !hasServerContext || matchesBackend;
    }

    private Set<String> toLowercaseSet(Iterable<?> values) {
        Set<String> lowered = new LinkedHashSet<>();
        for (Object value : values) {
            String text = asString(value).toLowerCase(Locale.ROOT);
            if (!text.isBlank()) {
                lowered.add(text);
            }
        }
        return lowered;
    }

    private Object resolveQueryOptions(Player player) {
        Object contextManager = invoke(luckPerms, "getContextManager");
        Object optionalQueryOptions = invoke(contextManager, "getQueryOptions", player);
        Object staticQueryOptions = invoke(contextManager, "getStaticQueryOptions");
        return invoke(optionalQueryOptions, "orElse", staticQueryOptions);
    }

    private Iterable<?> asIterable(Object value) {
        if (value == null) {
            return Collections.emptyList();
        }
        if (value instanceof Iterable<?> iterable) {
            return iterable;
        }
        if (value.getClass().isArray()) {
            int length = java.lang.reflect.Array.getLength(value);
            Set<Object> set = new LinkedHashSet<>();
            for (int index = 0; index < length; index++) {
                set.add(java.lang.reflect.Array.get(value, index));
            }
            return set;
        }
        return Collections.emptyList();
    }

    private String asString(Object value) {
        return Objects.toString(value, "").trim();
    }

    private Object invokeStatic(Class<?> targetClass, String methodName, Object... args) {
        Method method = findMethod(targetClass, methodName, args);
        try {
            return method.invoke(null, args);
        } catch (IllegalAccessException | InvocationTargetException exception) {
            throw new IllegalStateException("Could not invoke static method " + methodName, exception);
        }
    }

    private Object invoke(Object target, String methodName, Object... args) {
        Method method = findMethod(target.getClass(), methodName, args);
        try {
            return method.invoke(target, args);
        } catch (IllegalAccessException | InvocationTargetException exception) {
            throw new IllegalStateException("Could not invoke method " + methodName, exception);
        }
    }

    private Method findMethod(Class<?> targetClass, String methodName, Object... args) {
        for (Method method : targetClass.getMethods()) {
            if (!method.getName().equals(methodName)) {
                continue;
            }

            Class<?>[] parameterTypes = method.getParameterTypes();
            if (parameterTypes.length != args.length) {
                continue;
            }
            if (!isCompatible(parameterTypes, args)) {
                continue;
            }
            return method;
        }

        throw new IllegalStateException("Method not found: " + targetClass.getName() + "#" + methodName);
    }

    private boolean isCompatible(Class<?>[] parameterTypes, Object[] args) {
        for (int index = 0; index < parameterTypes.length; index++) {
            Class<?> parameterType = wrap(parameterTypes[index]);
            Object argument = args[index];

            if (argument == null) {
                if (parameterType.isPrimitive()) {
                    return false;
                }
                continue;
            }

            if (!parameterType.isAssignableFrom(argument.getClass())) {
                return false;
            }
        }
        return true;
    }

    private Class<?> wrap(Class<?> type) {
        if (!type.isPrimitive()) {
            return type;
        }

        return switch (type.getName()) {
            case "boolean" -> Boolean.class;
            case "byte" -> Byte.class;
            case "short" -> Short.class;
            case "int" -> Integer.class;
            case "long" -> Long.class;
            case "float" -> Float.class;
            case "double" -> Double.class;
            case "char" -> Character.class;
            default -> type;
        };
    }

    public record GroupCheckResult(boolean matches, String reason, Set<String> groups) {
    }
}
