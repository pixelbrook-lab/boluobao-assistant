package io.local.blbhook.export;

import android.app.Application;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Locale;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;

public final class ChapterCacheAccess {
    public enum DbKind {
        ENCRYPTED,
        LEGACY,
        UNKNOWN
    }

    public static final int SNAPSHOT_ABSENT = -1;
    public static final int SNAPSHOT_NOT_DOWNLOADED = 0;
    public static final int SNAPSHOT_DOWNLOADED = 1;

    private static final String TAG = "BLBHook";
    private static final String DAO_CLASS = "com.sf.model.ChapterContentDao";
    private static final String CONTENT_CLASS = "com.sf.model.ChapterContent";
    private static final String CHAPTER_DAO_CLASS = "com.sf.model.ChapterDao";
    private static final String CHAPTER_CLASS = "com.sf.model.Chapter";
    private static final String MANAGER_CLASS = "zw.se";
    private static final String ENCRYPTED_DB_NAME = "sf.green.orm.e.db";
    private static final String LEGACY_DB_NAME = "sf.green.orm.db";
    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static final AtomicBoolean HOST_RESOLVED_LOGGED = new AtomicBoolean(false);
    private static final Object RESOLVE_LOCK = new Object();

    private static volatile ClassLoader hostLoader;
    private static volatile Object chapterContentDao;
    private static volatile boolean encryptedDaoBound;
    private static volatile Object legacyContentDao;
    private static volatile Object chapterDao;
    private static volatile Method loadMethod;
    private static volatile Method deleteMethod;
    private static volatile Method getContentMethod;
    private static volatile Field databaseField;
    private static volatile Method dbPathMethod;
    private static volatile Method chapLoadMethod;
    private static volatile Method chapInsertMethod;
    private static volatile Method chapDeleteMethod;
    private static volatile Method chapIsDownloadMethod;
    private static volatile Method chapSetIsDownloadMethod;
    private static volatile Class<?> daoType;
    private static volatile Class<?> contentType;
    private static volatile Class<?> chapterDaoType;
    private static volatile String failure = "缓存读取尚未初始化";

    private ChapterCacheAccess() {
    }

    public static void install(XposedModule module, Application application) {
        if (module == null || application == null || !INSTALLED.compareAndSet(false, true)) {
            return;
        }
        try {
            ClassLoader loader = application.getClassLoader();
            hostLoader = loader;
            final Class<?> exactDao = Class.forName(DAO_CLASS, false, loader);
            Class<?> exactContent = Class.forName(CONTENT_CLASS, false, loader);
            Method declaredLoad = findDeclaredMethod(exactDao, "load", long.class, Object.class);
            if (declaredLoad == null || Modifier.isStatic(declaredLoad.getModifiers())) {
                throw new NoSuchMethodException("ChapterContentDao inherited load(long)");
            }
            Method declaredDelete = findDeclaredMethod(exactDao, "delete", long.class, boolean.class);
            Method contentGetter = exactContent.getDeclaredMethod("getContent");
            if (!String.class.equals(contentGetter.getReturnType())) {
                throw new NoSuchMethodException("ChapterContent.getContent():String");
            }
            daoType = exactDao;
            contentType = exactContent;
            loadMethod = declaredLoad;
            declaredLoad.setAccessible(true);
            if (declaredDelete != null && !Modifier.isStatic(declaredDelete.getModifiers())
                    && boolean.class.equals(declaredDelete.getReturnType())) {
                declaredDelete.setAccessible(true);
                deleteMethod = declaredDelete;
            } else {
                deleteMethod = null;
            }
            getContentMethod = contentGetter;
            contentGetter.setAccessible(true);
            initDatabaseMeta(exactDao);
            initChapterDaoMeta(loader);
            module.hook(declaredLoad).setId("blbhook-chapter-cache-dao").intercept(chain -> {
                Object self = chain.getThisObject();
                if (self != null && self.getClass() == exactDao) {
                    bindObservedContentDao(self);
                }
                return chain.proceed();
            });
            failure = "请先打开任意章节一次，以启用缓存导出";
            resolveFromHostManager(loader, false);
            Log.i(TAG, "Chapter cache DAO capture ready declared="
                    + declaredLoad.getDeclaringClass().getName() + ".load(long)"
                    + " deleteReady=" + (deleteMethod != null)
                    + " encrypted=" + encryptedDaoBound
                    + " chapDaoReady=" + (chapterDao != null));
        } catch (Throwable error) {
            chapterContentDao = null;
            encryptedDaoBound = false;
            legacyContentDao = null;
            chapterDao = null;
            deleteMethod = null;
            failure = "当前宿主版本不支持缓存导出";
            Log.e(TAG, "Chapter cache DAO capture unavailable: "
                    + error.getClass().getSimpleName());
        }
    }

    public static boolean resolveFromHostManager(ClassLoader loader) {
        return resolveFromHostManager(loader, true);
    }

    static DbKind classifyDbPath(String dbPath) {
        if (dbPath == null || dbPath.trim().isEmpty()) {
            return DbKind.UNKNOWN;
        }
        String lower = dbPath.trim().toLowerCase(Locale.ROOT);
        if (lower.endsWith(ENCRYPTED_DB_NAME) || lower.contains("/" + ENCRYPTED_DB_NAME)
                || lower.contains("\\" + ENCRYPTED_DB_NAME)) {
            return DbKind.ENCRYPTED;
        }
        if (lower.endsWith(LEGACY_DB_NAME) || lower.contains("/" + LEGACY_DB_NAME)
                || lower.contains("\\" + LEGACY_DB_NAME)) {
            return DbKind.LEGACY;
        }
        return DbKind.UNKNOWN;
    }

    static boolean shouldReplacePrimary(Object currentDao, boolean currentEncrypted, DbKind incoming) {
        if (incoming == DbKind.ENCRYPTED) {
            return true;
        }
        return currentDao == null && !currentEncrypted && incoming != DbKind.LEGACY;
    }

    public static boolean isReady() {
        ensureResolved();
        return chapterContentDao != null && loadMethod != null && getContentMethod != null;
    }

    public static boolean canDelete() {
        ensureResolved();
        return chapterContentDao != null && deleteMethod != null;
    }

    public static String unavailableMessage() {
        return isReady() ? "" : failure;
    }

    public static Object load(long chapId) throws Exception {
        ensureResolved();
        Object receiver = chapterContentDao;
        Method method = loadMethod;
        Class<?> expectedContent = contentType;
        if (receiver == null || method == null || expectedContent == null) {
            throw new IllegalStateException("ChapterContentDao has not been captured");
        }
        Object result = invokeMethod(method, receiver, chapId);
        if (result != null && !expectedContent.isInstance(result)) {
            throw new IllegalStateException("Unexpected ChapterContentDao result type");
        }
        return result;
    }

    public static boolean delete(long chapId) throws Exception {
        ensureResolved();
        Object receiver = chapterContentDao;
        Method method = deleteMethod;
        if (receiver == null || method == null) {
            throw new IllegalStateException("ChapterContentDao delete(long) is unavailable");
        }
        Object result = invokeMethod(method, receiver, chapId);
        if (!(result instanceof Boolean)) {
            throw new IllegalStateException("Unexpected ChapterContentDao delete result type");
        }
        Object legacy = legacyContentDao;
        if (legacy != null && legacy != receiver) {
            try {
                invokeMethod(method, legacy, chapId);
            } catch (Throwable ignored) {
            }
        }
        return ((Boolean) result).booleanValue();
    }

    public static Integer snapshotChapterDownloadState(long chapId) {
        ensureResolved();
        Object cDao = chapterDao;
        Method load = chapLoadMethod;
        Method isDl = chapIsDownloadMethod;
        if (cDao == null || load == null || isDl == null) {
            return null;
        }
        try {
            Object chapter = invokeMethod(load, cDao, chapId);
            if (chapter == null) {
                return Integer.valueOf(SNAPSHOT_ABSENT);
            }
            Object value = invokeMethod(isDl, chapter);
            return Boolean.TRUE.equals(value)
                    ? Integer.valueOf(SNAPSHOT_DOWNLOADED)
                    : Integer.valueOf(SNAPSHOT_NOT_DOWNLOADED);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void restoreChapterDownloadState(long chapId, Integer snapshotState) {
        if (snapshotState == null || snapshotState.intValue() == SNAPSHOT_DOWNLOADED) {
            return;
        }
        ensureResolved();
        Object cDao = chapterDao;
        if (cDao == null) {
            return;
        }
        try {
            if (snapshotState.intValue() == SNAPSHOT_ABSENT) {
                Method del = chapDeleteMethod;
                if (del != null) {
                    invokeMethod(del, cDao, chapId);
                    return;
                }
            }
            Method load = chapLoadMethod;
            Method isDl = chapIsDownloadMethod;
            Method setDl = chapSetIsDownloadMethod;
            Method insert = chapInsertMethod;
            if (load == null || setDl == null || insert == null) {
                return;
            }
            Object chapter = invokeMethod(load, cDao, chapId);
            if (chapter == null) {
                return;
            }
            if (isDl == null || Boolean.TRUE.equals(invokeMethod(isDl, chapter))) {
                invokeMethod(setDl, chapter, Boolean.FALSE);
                invokeMethod(insert, cDao, chapter);
            }
        } catch (Throwable error) {
            Log.w(TAG, "Chapter download flag restore failed: "
                    + error.getClass().getSimpleName());
        }
    }

    private static void ensureResolved() {
        if (chapterContentDao != null && encryptedDaoBound && chapterDao != null) {
            return;
        }
        ClassLoader loader = hostLoader;
        if (loader != null) {
            resolveFromHostManager(loader, true);
        }
    }

    private static boolean resolveFromHostManager(ClassLoader loader, boolean allowInit) {
        if (loader == null) {
            return false;
        }
        synchronized (RESOLVE_LOCK) {
            Class<?> exactDao = daoType;
            if (exactDao == null) {
                return false;
            }
            try {
                Class<?> seType = Class.forName(MANAGER_CLASS, false, loader);
                Object seObj = readFieldQuietly(seType, null, "F");
                if (seObj == null && allowInit) {
                    Method t6 = seType.getDeclaredMethod("T6");
                    if (Modifier.isStatic(t6.getModifiers())) {
                        t6.setAccessible(true);
                        seObj = t6.invoke(null);
                    }
                }
                if (seObj == null) {
                    return encryptedDaoBound;
                }
                if (chapterDao == null && chapterDaoType != null) {
                    Object chapDaoCandidate = readFieldQuietly(seType, seObj, "i");
                    if (chapterDaoType.isInstance(chapDaoCandidate)) {
                        chapterDao = chapDaoCandidate;
                    }
                }
                Object legacyCandidate = readFieldQuietly(seType, seObj, "l");
                if (exactDao.isInstance(legacyCandidate)
                        && classifyDbPath(dbPathOf(legacyCandidate)) == DbKind.LEGACY) {
                    legacyContentDao = legacyCandidate;
                }
                Object primaryCandidate = readFieldQuietly(seType, seObj, "k");
                if (exactDao.isInstance(primaryCandidate)) {
                    bindObservedContentDao(primaryCandidate);
                }
                if (!encryptedDaoBound && allowInit) {
                    Method m2 = seType.getDeclaredMethod("M2");
                    m2.setAccessible(true);
                    Object m2Candidate = m2.invoke(seObj);
                    if (exactDao.isInstance(m2Candidate)) {
                        bindObservedContentDao(m2Candidate);
                    }
                }
                if (chapterContentDao != null && HOST_RESOLVED_LOGGED.compareAndSet(false, true)) {
                    Log.i(TAG, "Chapter cache DAO resolved from zw.se encrypted="
                            + encryptedDaoBound + " chapDaoReady=" + (chapterDao != null));
                }
                return chapterContentDao != null;
            } catch (Throwable error) {
                if (allowInit && HOST_RESOLVED_LOGGED.compareAndSet(false, true)) {
                    Log.w(TAG, "Host manager DAO resolution failed: "
                            + error.getClass().getSimpleName());
                }
                return chapterContentDao != null;
            }
        }
    }

    private static void bindObservedContentDao(Object candidate) {
        if (candidate == null) {
            return;
        }
        String path = dbPathOf(candidate);
        DbKind kind = classifyDbPath(path);
        if (kind == DbKind.LEGACY) {
            legacyContentDao = candidate;
            return;
        }
        if (shouldReplacePrimary(chapterContentDao, encryptedDaoBound, kind)) {
            chapterContentDao = candidate;
            if (kind == DbKind.ENCRYPTED) {
                encryptedDaoBound = true;
            }
            failure = "";
        }
    }

    private static void initDatabaseMeta(Class<?> exactDao) {
        Field field = findField(exactDao, "database");
        if (field == null) {
            return;
        }
        field.setAccessible(true);
        databaseField = field;
        try {
            Method getPath = field.getType().getMethod("getPath");
            if (String.class.equals(getPath.getReturnType())) {
                getPath.setAccessible(true);
                dbPathMethod = getPath;
            }
        } catch (Throwable ignored) {
        }
    }

    private static void initChapterDaoMeta(ClassLoader loader) {
        try {
            Class<?> cDao = Class.forName(CHAPTER_DAO_CLASS, false, loader);
            Class<?> cModel = Class.forName(CHAPTER_CLASS, false, loader);
            Method cLoad = findDeclaredMethod(cDao, "load", long.class, Object.class);
            Method cDel = findDeclaredMethod(cDao, "delete", long.class, boolean.class);
            Method cInsert = findDeclaredMethod(cDao, "insertOrReplace", Object.class, void.class);
            Method isDl = resolveZeroArgBoolean(cModel, "getIsDownload", "isDownload");
            Method setDl = cModel.getMethod("setIsDownload", boolean.class);
            if (cLoad != null && cInsert != null && isDl != null && setDl != null) {
                cLoad.setAccessible(true);
                cInsert.setAccessible(true);
                isDl.setAccessible(true);
                setDl.setAccessible(true);
                if (cDel != null) {
                    cDel.setAccessible(true);
                }
                chapterDaoType = cDao;
                chapLoadMethod = cLoad;
                chapDeleteMethod = cDel;
                chapInsertMethod = cInsert;
                chapIsDownloadMethod = isDl;
                chapSetIsDownloadMethod = setDl;
            }
        } catch (Throwable ignored) {
        }
    }

    private static Method resolveZeroArgBoolean(Class<?> type, String... names) {
        for (String name : names) {
            try {
                Method method = type.getMethod(name);
                if (boolean.class.equals(method.getReturnType())
                        || Boolean.class.equals(method.getReturnType())) {
                    return method;
                }
            } catch (NoSuchMethodException ignored) {
            }
        }
        return null;
    }

    private static String dbPathOf(Object dao) {
        Field field = databaseField;
        Method getPath = dbPathMethod;
        if (dao == null || field == null || getPath == null) {
            return "";
        }
        try {
            Object db = field.get(dao);
            Object path = db == null ? null : getPath.invoke(db);
            return path instanceof String ? (String) path : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static Object readFieldQuietly(Class<?> owner, Object instance, String name) {
        Class<?> current = owner;
        while (current != null) {
            try {
                Field field = current.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(instance);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static Field findField(Class<?> type, String name) {
        Class<?> current = type;
        while (current != null) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    private static Object invokeMethod(Method method, Object receiver, Object... args)
            throws Exception {
        try {
            return method.invoke(receiver, args);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getTargetException();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            throw error;
        }
    }

    public static String contentOf(Object chapterContent) throws Exception {
        if (chapterContent == null) {
            return null;
        }
        Class<?> expectedContent = contentType;
        Method getter = getContentMethod;
        if (expectedContent == null || getter == null || !expectedContent.isInstance(chapterContent)) {
            throw new IllegalStateException("Invalid ChapterContent object");
        }
        try {
            Object value = getter.invoke(chapterContent);
            if (value != null && !(value instanceof String)) {
                throw new IllegalStateException("Unexpected getContent result type");
            }
            return (String) value;
        } catch (InvocationTargetException error) {
            Throwable cause = error.getTargetException();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            throw error;
        }
    }

    private static Method findDeclaredMethod(Class<?> concreteDao, String name,
                                             Class<?> paramType, Class<?> preferredReturn) {
        Queue<Class<?>> pending = new ArrayDeque<Class<?>>();
        Set<Class<?>> visited = new HashSet<Class<?>>();
        pending.add(concreteDao);
        Method fallback = null;
        while (!pending.isEmpty()) {
            Class<?> current = pending.remove();
            if (current == null || !visited.add(current)) {
                continue;
            }
            for (Method method : current.getDeclaredMethods()) {
                Class<?>[] parameters = method.getParameterTypes();
                if (!name.equals(method.getName()) || parameters.length != 1
                        || parameters[0] != paramType) {
                    continue;
                }
                if (preferredReturn.equals(method.getReturnType())) {
                    return method;
                }
                if (fallback == null) {
                    fallback = method;
                }
            }
            Class<?> parent = current.getSuperclass();
            if (parent != null) {
                pending.add(parent);
            }
            for (Class<?> iface : current.getInterfaces()) {
                pending.add(iface);
            }
        }
        return fallback;
    }
}
