/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

/*
 * The window handle of an AWT component, through the AWT native interface (JAWT).
 *
 * The file needs no JDK header. It mirrors the few types of jni.h and jawt.h that it uses, and it
 * finds JAWT_GetAWT at run time in the libjawt of the running JDK. So one zig command builds it for
 * every system, and the library links against the C library only.
 */

#include "kitecanvas.h"

/* Mirrors of jawt.h. The layout must stay equal to the header of the JDK. */
typedef struct { jint x, y, width, height; } JawtRectangle;

struct JawtDrawingSurface;

typedef struct {
    void *platformInfo;
    struct JawtDrawingSurface *ds;
    JawtRectangle bounds;
    jint clipSize;
    JawtRectangle *clip;
} JawtDrawingSurfaceInfo;

typedef struct JawtDrawingSurface {
    JNIEnv *env;
    jobject target;
    jint (KC_CALL *Lock)(struct JawtDrawingSurface *ds);
    JawtDrawingSurfaceInfo *(KC_CALL *GetDrawingSurfaceInfo)(struct JawtDrawingSurface *ds);
    void (KC_CALL *FreeDrawingSurfaceInfo)(JawtDrawingSurfaceInfo *dsi);
    void (KC_CALL *Unlock)(struct JawtDrawingSurface *ds);
} JawtDrawingSurface;

typedef struct {
    jint version;
    JawtDrawingSurface *(KC_CALL *GetDrawingSurface)(JNIEnv *env, jobject target);
    void (KC_CALL *FreeDrawingSurface)(JawtDrawingSurface *ds);
    void (KC_CALL *Lock)(JNIEnv *env);
    void (KC_CALL *Unlock)(JNIEnv *env);
    jobject (KC_CALL *GetComponent)(JNIEnv *env, void *platformInfo);
    jobject (KC_CALL *CreateEmbeddedFrame)(JNIEnv *env, void *platformInfo);
    void (KC_CALL *SetBounds)(JNIEnv *env, jobject frame, jint x, jint y, jint w, jint h);
    void (KC_CALL *SynthesizeWindowActivation)(JNIEnv *env, jobject frame, jboolean activate);
} Jawt;

typedef jboolean (KC_CALL *GetAwtFunction)(JNIEnv *env, Jawt *awt);

#define JAWT_LOCK_ERROR 0x00000001
#define JAWT_VERSION_9 0x00090000

static GetAwtFunction getAwt;

static jint awtOf(JNIEnv *env, Jawt *awt) {
    if (getAwt == NULL) return KC_NOT_LOADED;
    // On macOS, version 1.7 and later imply the CALayer mode. The JDK refuses them with the old flag.
    awt->version = JAWT_VERSION_9;
    return getAwt(env, awt) ? KC_OK : KC_GET_AWT_FAILED;
}

KC_EXPORT jint KC_CALL JNI_OnLoad(void *vm, void *reserved) {
    (void)vm;
    (void)reserved;
    return KC_JNI_VERSION;
}

/* Slots of the JNI function table. The JNI specification fixes them for good. */
#define KC_GET_STRING_UTF_CHARS 169
#define KC_RELEASE_STRING_UTF_CHARS 170

typedef const char *(KC_CALL *GetStringUtfChars)(JNIEnv *env, jstring string, jboolean *isCopy);
typedef void (KC_CALL *ReleaseStringUtfChars)(JNIEnv *env, jstring string, const char *chars);

/*
 * Finds JAWT_GetAWT in the libjawt at [path]. Java loaded that library before, so this call takes the
 * same copy.
 */
KC_EXPORT jint KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_loadJawt(
    JNIEnv *env, jclass cls, jstring path) {
    (void)cls;
    void **table = *(void ***)env;
    const char *chars = ((GetStringUtfChars)table[KC_GET_STRING_UTF_CHARS])(env, path, NULL);
    if (chars == NULL) return KC_NO_JAWT_LIBRARY;
#ifdef _WIN32
    // Java has loaded the library, so its name finds it. The path can hold letters that the code page has not.
    HMODULE library = GetModuleHandleW(L"jawt.dll");
#else
    void *library = dlopen(chars, RTLD_NOW | RTLD_LOCAL);
#endif
    ((ReleaseStringUtfChars)table[KC_RELEASE_STRING_UTF_CHARS])(env, path, chars);
    if (library == NULL) return KC_NO_JAWT_LIBRARY;
#ifdef _WIN32
    getAwt = (GetAwtFunction)(void *)GetProcAddress(library, "JAWT_GetAWT");
#else
    getAwt = (GetAwtFunction)dlsym(library, "JAWT_GetAWT");
#endif
    return getAwt == NULL ? KC_NO_GET_AWT : KC_OK;
}

KC_EXPORT jint KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_abiVersion(JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    return KC_ABI_VERSION;
}

/*
 * Locks the drawing surface of [component], gives its platform info to [use], and unlocks it again.
 * Returns a KC_ code.
 */
typedef jint (*UseInfo)(JawtDrawingSurfaceInfo *info, void *arg);

static jint withSurfaceInfo(JNIEnv *env, jobject component, UseInfo use, void *arg) {
    Jawt awt;
    jint result = awtOf(env, &awt);
    if (result != KC_OK) return result;
    JawtDrawingSurface *ds = awt.GetDrawingSurface(env, component);
    if (ds == NULL) return KC_NO_DRAWING_SURFACE;
    jint lock = ds->Lock(ds);
    if ((lock & JAWT_LOCK_ERROR) != 0) {
        awt.FreeDrawingSurface(ds);
        return KC_LOCK_FAILED;
    }
    JawtDrawingSurfaceInfo *info = ds->GetDrawingSurfaceInfo(ds);
    if (info == NULL || info->platformInfo == NULL) {
        if (info != NULL) ds->FreeDrawingSurfaceInfo(info);
        ds->Unlock(ds);
        awt.FreeDrawingSurface(ds);
        return KC_NO_SURFACE_INFO;
    }
    result = use(info, arg);
    ds->FreeDrawingSurfaceInfo(info);
    ds->Unlock(ds);
    awt.FreeDrawingSurface(ds);
    return result;
}

/*
 * The first two pointer-size fields of the platform info. On Windows the first is the HWND. On X11
 * the first is the window (an XID) and the second is the Display pointer.
 */
static jint readHandles(JawtDrawingSurfaceInfo *info, void *arg) {
    jlong *out = (jlong *)arg;
    uintptr_t *fields = (uintptr_t *)info->platformInfo;
    out[0] = (jlong)fields[0];
    out[1] = (jlong)fields[1];
    return KC_OK;
}

/*
 * Returns field [index] (0 or 1) of the platform info of [component], or a KC_ code below zero.
 * Not for macOS, where the platform info is an Objective-C object.
 * A handle is a pointer or an XID, so it is never negative as a 64-bit number on these systems.
 */
KC_EXPORT jlong KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_windowHandle(
    JNIEnv *env, jclass cls, jobject component, jint index) {
    (void)cls;
    jlong handles[2] = { 0, 0 };
    jint result = withSurfaceInfo(env, component, readHandles, handles);
    if (result != KC_OK) return result;
    return handles[index == 1 ? 1 : 0];
}

#ifdef __APPLE__
typedef struct { double x, y, width, height; } KcRect;
typedef void *(*MsgSend0)(void *receiver, void *selector);
typedef void *(*MsgSend1)(void *receiver, void *selector, void *argument);
typedef void (*MsgSendRect)(void *receiver, void *selector, KcRect rect);
typedef void *(*RegisterSelector)(const char *name);
typedef void *(*GetClass)(const char *name);
typedef void (*DispatchAsync)(void *queue, void *context, void (*work)(void *context));
typedef void *(*CreateColor)(double red, double green, double blue, double alpha);

static void *objcMsgSend;
static RegisterSelector sel;
static GetClass getClass;
static DispatchAsync dispatchAsync;
static void *mainQueue;

static jint findObjc(void) {
    static atomic_flag lock = ATOMIC_FLAG_INIT;
    kcLock(&lock);
    if (objcMsgSend == NULL) {
        sel = (RegisterSelector)dlsym(RTLD_DEFAULT, "sel_registerName");
        getClass = (GetClass)dlsym(RTLD_DEFAULT, "objc_getClass");
        dispatchAsync = (DispatchAsync)dlsym(RTLD_DEFAULT, "dispatch_async_f");
        mainQueue = dlsym(RTLD_DEFAULT, "_dispatch_main_q");
        objcMsgSend = dlsym(RTLD_DEFAULT, "objc_msgSend");
    }
    kcUnlock(&lock);
    return objcMsgSend != NULL && sel != NULL && getClass != NULL && dispatchAsync != NULL && mainQueue != NULL ? KC_OK : KC_NO_OBJC;
}

static void *newLayer(void) {
    return ((MsgSend0)objcMsgSend)(((MsgSend0)objcMsgSend)(getClass("CALayer"), sel("alloc")), sel("init"));
}

/* What to do with the layer of a component, and where the component is in the content of its window. */
typedef struct {
    int setsLayer;
    void *layer;
    KcRect bounds;
} LayerRequest;

/* A layer change that runs on the main thread. AWT reads its window layer there too. */
typedef struct {
    void *surfaceLayers;
    LayerRequest request;
} LayerChange;

static void applyLayerChange(void *context) {
    LayerChange *change = (LayerChange *)context;
    if (change->request.setsLayer) ((MsgSend1)objcMsgSend)(change->surfaceLayers, sel("setLayer:"), change->request.layer);
    // AWTSurfaceLayers counts y from the top of the window content and turns it into layer coordinates.
    ((MsgSendRect)objcMsgSend)(change->surfaceLayers, sel("setBounds:"), change->request.bounds);
    if (change->request.layer != NULL) ((MsgSend0)objcMsgSend)(change->request.layer, sel("release"));
    ((MsgSend0)objcMsgSend)(change->surfaceLayers, sel("release"));
    free(change);
}

/*
 * Sets the layer of the JAWT_SurfaceLayers object, or only its place. The change runs on the main
 * thread, and this thread does not wait for it. Both objects are retained until then.
 *
 * No layer means a new empty one: after setLayer:nil the JDK keeps a pointer to the layer that it
 * released, and its next setBounds or setLayer crashes.
 */
static jint changeLayer(JawtDrawingSurfaceInfo *info, void *arg) {
    if (findObjc() != KC_OK) return KC_NO_OBJC;
    LayerChange *change = (LayerChange *)malloc(sizeof(LayerChange));
    if (change == NULL) return KC_NO_OBJC;
    change->request = *(LayerRequest *)arg;
    change->surfaceLayers = ((MsgSend0)objcMsgSend)(info->platformInfo, sel("retain"));
    if (change->request.setsLayer) {
        void *layer = change->request.layer;
        change->request.layer = layer == NULL ? newLayer() : ((MsgSend0)objcMsgSend)(layer, sel("retain"));
    }
    dispatchAsync(mainQueue, change, applyLayerChange);
    return KC_OK;
}

/* A new CALayer filled with [rgb]. The caller owns it. */
static void *colorLayer(jint rgb) {
    CreateColor createColor = (CreateColor)dlsym(RTLD_DEFAULT, "CGColorCreateSRGB");
    if (createColor == NULL || findObjc() != KC_OK) return NULL;
    void *layer = newLayer();
    void *color = createColor(((rgb >> 16) & 0xFF) / 255.0, ((rgb >> 8) & 0xFF) / 255.0, (rgb & 0xFF) / 255.0, 1.0);
    ((MsgSend1)objcMsgSend)(layer, sel("setBackgroundColor:"), color);
    void (*release)(void *) = (void (*)(void *))dlsym(RTLD_DEFAULT, "CGColorRelease");
    if (release != NULL) release(color);
    return layer;
}
#endif

/*
 * macOS only. With [setsLayer], shows the CALayer at [layer] over [component], or removes the layer when
 * [layer] is 0. The layer goes to ([x], [y]) in the content of the window, counted from its top left.
 */
KC_EXPORT jint KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_setLayer(
    JNIEnv *env, jclass cls, jobject component, jboolean setsLayer, jlong layer, jint x, jint y, jint width, jint height) {
    (void)cls;
#ifdef __APPLE__
    LayerRequest request = { setsLayer, (void *)(intptr_t)layer, { x, y, width, height } };
    return withSurfaceInfo(env, component, changeLayer, &request);
#else
    (void)env;
    (void)component;
    (void)setsLayer;
    (void)layer;
    (void)x;
    (void)y;
    (void)width;
    (void)height;
    return KC_NO_OBJC;
#endif
}

#ifdef __linux__
typedef void *(*XCreateGcFunction)(void *display, unsigned long drawable, unsigned long mask, void *values);
typedef int (*XSetForegroundFunction)(void *display, void *gc, unsigned long color);
typedef int (*XFillRectangleFunction)(void *display, unsigned long drawable, void *gc, int x, int y, unsigned w, unsigned h);
typedef int (*XFreeGcFunction)(void *display, void *gc);
typedef int (*XSyncFunction)(void *display, int discard);
#endif

/* Fills the window of the component with [rgb] through its native handle. */
static jint fill(JawtDrawingSurfaceInfo *info, void *arg) {
    jint rgb = *(jint *)arg;
#if defined(_WIN32)
    HWND window = *(HWND *)info->platformInfo;
    RECT rect;
    GetClientRect(window, &rect);
    HDC dc = GetDC(window);
    HBRUSH brush = CreateSolidBrush(RGB((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF));
    FillRect(dc, &rect, brush);
    DeleteObject(brush);
    ReleaseDC(window, dc);
    return KC_OK;
#elif defined(__APPLE__)
    void *layer = colorLayer(rgb);
    if (layer == NULL) return KC_NO_OBJC;
    // The tests fill a component that is a direct child of a window with no title bar.
    LayerRequest request = { 1, layer, { info->bounds.x, info->bounds.y, info->bounds.width, info->bounds.height } };
    jint result = changeLayer(info, &request);
    ((MsgSend0)objcMsgSend)(layer, sel("release"));
    return result;
#else
    uintptr_t *fields = (uintptr_t *)info->platformInfo;
    unsigned long drawable = (unsigned long)fields[0];
    void *display = (void *)fields[1];
    void *x11 = dlopen("libX11.so.6", RTLD_NOW | RTLD_NOLOAD);
    if (x11 == NULL) return KC_NO_SURFACE_INFO;
    XCreateGcFunction createGc = (XCreateGcFunction)dlsym(x11, "XCreateGC");
    XSetForegroundFunction setForeground = (XSetForegroundFunction)dlsym(x11, "XSetForeground");
    XFillRectangleFunction fillRectangle = (XFillRectangleFunction)dlsym(x11, "XFillRectangle");
    XFreeGcFunction freeGc = (XFreeGcFunction)dlsym(x11, "XFreeGC");
    XSyncFunction sync = (XSyncFunction)dlsym(x11, "XSync");
    if (!createGc || !setForeground || !fillRectangle || !freeGc || !sync) return KC_NO_SURFACE_INFO;
    void *gc = createGc(display, drawable, 0, NULL);
    // A 24-bit TrueColor visual takes the colour as 0xRRGGBB.
    setForeground(display, gc, (unsigned long)(rgb & 0xFFFFFF));
    fillRectangle(display, drawable, gc, 0, 0, (unsigned)info->bounds.width, (unsigned)info->bounds.height);
    freeGc(display, gc);
    sync(display, 0);
    return KC_OK;
#endif
}

/*
 * Fills [component] with the colour [rgb] (0xRRGGBB) through its native window. On macOS it shows a
 * layer of that colour. Tests and samples use it to show that the handle works.
 */
KC_EXPORT jint KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_fillForTest(
    JNIEnv *env, jclass cls, jobject component, jint rgb) {
    (void)cls;
    return withSurfaceInfo(env, component, fill, &rgb);
}
