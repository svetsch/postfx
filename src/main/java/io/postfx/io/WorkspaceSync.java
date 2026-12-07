package io.postfx.io;

import io.postfx.engine.JsonUtil;
import io.postfx.model.Collection;
import io.postfx.model.Environment;
import io.postfx.model.Folder;
import io.postfx.model.Item;
import io.postfx.model.RequestItem;
import io.postfx.model.Settings;
import io.postfx.model.Workspace;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Brings the workspace in memory up to date with a newer version (written by another PostFX
 * instance and merged), in place: collections, folders, requests and environments that did not
 * change stay the same objects, so their open editors keep working; the ones that changed are
 * updated and reported, so that their editors can be rebuilt.
 */
public final class WorkspaceSync {

    /** What {@link #apply} changed. */
    public static final class Changes {
        /** Requests, folders, collections and environments updated in place (identity set). */
        public final Set<Object> changed = Collections.newSetFromMap(new IdentityHashMap<>());
        /** Requests, folders, collections and environments that are no longer in the workspace (identity set). */
        public final Set<Object> removed = Collections.newSetFromMap(new IdentityHashMap<>());
        public boolean tree, environments, globals, history, settings;

        public boolean isEmpty() {
            return !tree && !environments && !globals && !history && !settings;
        }
    }

    private final Changes changes = new Changes();

    private WorkspaceSync() {}

    /** Updates {@code target} to {@code source} (the active environment of {@code target} is kept). */
    public static Changes apply(Workspace target, Workspace source) {
        WorkspaceSync s = new WorkspaceSync();
        s.collections(target.collections, source.collections);
        s.environments(target.environments, source.environments);
        if (!json(target.globals).equals(json(source.globals))) {
            target.globals.clear();
            target.globals.addAll(source.globals);
            s.changes.globals = true;
        }
        if (!json(target.history).equals(json(source.history))) {
            target.history.clear();
            target.history.addAll(source.history);
            s.changes.history = true;
        }
        if (source.settings != null && !json(target.settings).equals(json(source.settings))) {
            copyFields(source.settings, target.settings);
            s.changes.settings = true;
        }
        return s.changes;
    }

    private void collections(List<Collection> target, List<Collection> source) {
        List<Collection> result = new ArrayList<>();
        for (Collection c : source) {
            Collection old = byId(target, c.id, Collection.class);
            if (old == null) {
                result.add(c);
                changes.tree = true;
            } else {
                folder(old, c);
                result.add(old);
            }
        }
        replace(target, result);
    }

    private void folder(Folder target, Folder source) {
        boolean own = !Objects.equals(target.name, source.name) || !Objects.equals(target.description, source.description)
                || !json(target.auth).equals(json(source.auth))
                || !Objects.equals(target.preRequestScript, source.preRequestScript)
                || !Objects.equals(target.testScript, source.testScript)
                || (target instanceof Collection tc && source instanceof Collection sc && !json(tc.variables).equals(json(sc.variables)));
        if (own) {
            target.name = source.name;
            target.description = source.description;
            target.auth = source.auth;
            target.preRequestScript = source.preRequestScript;
            target.testScript = source.testScript;
            if (target instanceof Collection tc && source instanceof Collection sc) tc.variables = sc.variables;
            changes.changed.add(target);
            changes.tree = true;
        }
        List<Item> result = new ArrayList<>();
        for (Item child : source.items) {
            Item old = byId(target.items, child.id, child.getClass());
            if (old == null) {
                result.add(child);
                changes.tree = true;
            } else if (old instanceof Folder f) {
                folder(f, (Folder) child);
                result.add(old);
            } else {
                RequestItem r = (RequestItem) old;
                if (!json(r).equals(json(child))) {
                    request(r, (RequestItem) child);
                    changes.changed.add(r);
                    changes.tree = true;
                }
                result.add(old);
            }
        }
        replace(target.items, result);
    }

    private static void request(RequestItem target, RequestItem source) {
        target.name = source.name;
        target.description = source.description;
        target.request = source.request;
        target.preRequestScript = source.preRequestScript;
        target.testScript = source.testScript;
        target.checks = source.checks;
        target.extractors = source.extractors;
        target.examples = source.examples;
    }

    private void environments(List<Environment> target, List<Environment> source) {
        List<Environment> result = new ArrayList<>();
        for (Environment e : source) {
            Environment old = byId(target, e.id, Environment.class);
            if (old == null) {
                result.add(e);
                changes.environments = true;
            } else {
                if (!json(old).equals(json(e))) {
                    old.name = e.name;
                    old.values.clear();
                    old.values.addAll(e.values);
                    changes.changed.add(old);
                    changes.environments = true;
                }
                result.add(old);
            }
        }
        for (Environment old : target) {
            if (result.stream().noneMatch(x -> x == old)) {
                changes.removed.add(old);
                changes.environments = true;
            }
        }
        if (!sameElements(target, result)) {
            target.clear();
            target.addAll(result);
            changes.environments = true;
        }
    }

    /** Sets the list to {@code result}, reporting the elements that are gone. */
    private <T> void replace(List<T> target, List<T> result) {
        for (T old : target) {
            if (result.stream().noneMatch(x -> x == old)) {
                changes.removed.add(old);
                changes.tree = true;
            }
        }
        if (!sameElements(target, result)) {
            target.clear();
            target.addAll(result);
            changes.tree = true;
        }
    }

    private static <T> boolean sameElements(List<T> a, List<T> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (a.get(i) != b.get(i)) return false;
        return true;
    }

    private static <T> T byId(List<? extends T> list, String id, Class<?> kind) {
        for (T x : list) {
            String xid = x instanceof Item i ? i.id : x instanceof Environment e ? e.id : null;
            if (x.getClass() == kind && Objects.equals(xid, id)) return x;
        }
        return null;
    }

    private static void copyFields(Settings from, Settings to) {
        for (Field f : Settings.class.getFields()) {
            if (Modifier.isStatic(f.getModifiers()) || Modifier.isFinal(f.getModifiers())) continue;
            try {
                f.set(to, f.get(from));
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static String json(Object o) {
        return JsonUtil.toJson(o);
    }
}
