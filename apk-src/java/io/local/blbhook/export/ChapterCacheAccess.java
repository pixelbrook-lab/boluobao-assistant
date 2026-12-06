package io.local.blbhook.export;

import android.app.Application;
import android.util.Log;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;

public final class ChapterCacheAccess {
    private static final String TAG = "BLBHook";
    private static final String DAO_CLASS = "com.sf.model.ChapterContentDao";
    private static final String CONTENT_CLASS = "com.sf.model.ChapterContent";
    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);

    private static volatile Object chapterContentDao;
    private static volatile Method loadMethod;
    private static volatile Method deleteMethod;
    private static volatile Method getContentMethod;
    private static volatile Class<?> daoType;
    private static volatile Class<?> contentType;
    private static volatile String failure = "缓存读取尚未初始化";

    private ChapterCacheAccess() {
    }

    public static void install(XposedModule module, Application application) {
        if (module == null || application == null || !INSTALLED.compareAndSet(false, true)) {
            return;
        }
        try {
            ClassLoader loader = application.getClassLoader();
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
            module.hook(declaredLoad).setId("blbhook-chapter-cache-dao").intercept(chain -> {
                Object self = chain.getThisObject();
                if (self != null && self.getClass() == exactDao) {
                    chapterContentDao = self;
                    failure = "";
                }
                return chain.proceed();
            });
            failure = "请先打开任意章节一次，以启用缓存导出";
            Log.i(TAG, "Chapter cache DAO capture ready declared="
                    + declaredLoad.getDeclaringClass().getName() + ".load(long)"
                    + " deleteReady=" + (deleteMethod != null));
        } catch (Throwable error) {
            chapterContentDao = null;
            deleteMethod = null;
            failure = "当前宿主版本不支持缓存导出";
            Log.e(TAG, "Chapter cache DAO capture unavailable: "
                    + error.getClass().getSimpleName());
        }
    }

    public static boolean isReady() {
        return chapterContentDao != null && loadMethod != null && getContentMethod != null;
    }

    public static boolean canDelete() {
        return chapterContentDao != null && deleteMethod != null;
    }

    public static String unavailableMessage() {
        return isReady() ? "" : failure;
    }

    public static Object load(long chapId) throws Exception {
        Object receiver = chapterContentDao;
        Method method = loadMethod;
        Class<?> expectedContent = contentType;
        if (receiver == null || method == null || expectedContent == null) {
            throw new IllegalStateException("ChapterContentDao has not been captured");
        }
        Object result;
        try {
            result = method.invoke(receiver, chapId);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getTargetException();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            throw error;
        }
        if (result != null && !expectedContent.isInstance(result)) {
            throw new IllegalStateException("Unexpected ChapterContentDao result type");
        }
        return result;
    }

    public static boolean delete(long chapId) throws Exception {
        Object receiver = chapterContentDao;
        Method method = deleteMethod;
        if (receiver == null || method == null) {
            throw new IllegalStateException("ChapterContentDao delete(long) is unavailable");
        }
        Object result;
        try {
            result = method.invoke(receiver, chapId);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getTargetException();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            throw error;
        }
        if (!(result instanceof Boolean)) {
            throw new IllegalStateException("Unexpected ChapterContentDao delete result type");
        }
        return ((Boolean) result).booleanValue();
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
