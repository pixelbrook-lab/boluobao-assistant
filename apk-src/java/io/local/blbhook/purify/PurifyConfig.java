package io.local.blbhook.purify;

import java.util.List;

import io.local.blbhook.Prefs;

/**
 * Configuration reader/writer for purification switches backed by {@link Store}.
 * Uses {@link Prefs} by default at runtime and accepts an in-memory store for JVM tests.
 */
public final class PurifyConfig {
    public static final String MASTER_KEY = "purify_master_enabled";
    private static final String PREFIX = "purify_rule_";

    public interface Store {
        boolean getBoolean(String key, boolean fallback);

        void putBoolean(String key, boolean value);
    }

    private static final PurifyConfig SHARED = new PurifyConfig(new Store() {
        @Override
        public boolean getBoolean(String key, boolean fallback) {
            return Prefs.getBoolean(key, fallback);
        }

        @Override
        public void putBoolean(String key, boolean value) {
            Prefs.putBoolean(key, value);
        }
    });

    private final Store store;

    public PurifyConfig(Store store) {
        if (store == null) {
            throw new IllegalArgumentException("store");
        }
        this.store = store;
    }

    public static PurifyConfig shared() {
        return SHARED;
    }

    public boolean isMasterEnabled() {
        return store.getBoolean(MASTER_KEY, true);
    }

    public void setMasterEnabled(boolean enabled) {
        store.putBoolean(MASTER_KEY, enabled);
    }

    public boolean isRuleEnabled(String key) {
        PurifySpec.Rule rule = PurifySpec.rule(key);
        boolean fallback = rule != null && rule.defaultEnabled;
        return store.getBoolean(PREFIX + key, fallback);
    }

    public void setRuleEnabled(String key, boolean enabled) {
        store.putBoolean(PREFIX + key, enabled);
    }

    public boolean isEffective(String key) {
        return isMasterEnabled() && isRuleEnabled(key);
    }

    public int countEnabledInGroup(String groupId) {
        List<PurifySpec.Rule> rules = PurifySpec.rulesInGroup(groupId);
        int count = 0;
        for (int i = 0; i < rules.size(); i++) {
            if (isRuleEnabled(rules.get(i).key)) {
                count++;
            }
        }
        return count;
    }

    public int countAllEnabled() {
        List<PurifySpec.Rule> rules = PurifySpec.rules();
        int count = 0;
        for (int i = 0; i < rules.size(); i++) {
            if (isRuleEnabled(rules.get(i).key)) {
                count++;
            }
        }
        return count;
    }

    public void setGroupEnabled(String groupId, boolean enabled) {
        List<PurifySpec.Rule> rules = PurifySpec.rulesInGroup(groupId);
        for (int i = 0; i < rules.size(); i++) {
            setRuleEnabled(rules.get(i).key, enabled);
        }
    }

    public void resetDefaults() {
        setMasterEnabled(true);
        List<PurifySpec.Rule> rules = PurifySpec.rules();
        for (int i = 0; i < rules.size(); i++) {
            PurifySpec.Rule rule = rules.get(i);
            setRuleEnabled(rule.key, rule.defaultEnabled);
        }
    }
}
