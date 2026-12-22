/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

/*
 * The OpenGL context of the JVM GL host (AwtGlClient.kt).
 *
 * On Linux it is a GLX context on the X11 window of the canvas, on a connection of its own. On macOS
 * it is a CGL context with no window: the client draws into a framebuffer whose colour texture is an
 * IOSurface, and each frame shows as the contents of a layer that AWT shows over the canvas.
 * Windows has no context here. Every library and function is found at run time.
 *
 * Every function except the layer functions runs on the render thread of the host.
 */

#include "kitecanvas.h"

#include <string.h>
#include <stdio.h>

#define GL_COLOR_BUFFER_BIT 0x4000
#define GL_SCISSOR_TEST 0x0C11
#define GL_VERSION 0x1F02
#define GL_FRAMEBUFFER 0x8D40
#define GL_RENDERBUFFER 0x8D41
#define GL_COLOR_ATTACHMENT0 0x8CE0
#define GL_DEPTH_ATTACHMENT 0x8D00
#define GL_DEPTH_STENCIL_ATTACHMENT 0x821A
#define GL_DEPTH_COMPONENT16 0x81A5
#define GL_DEPTH_COMPONENT24 0x81A6
#define GL_DEPTH24_STENCIL8 0x88F0
#define GL_FRAMEBUFFER_COMPLETE 0x8CD5
#define GL_TEXTURE_RECTANGLE 0x84F5
#define GL_RGBA 0x1908
#define GL_BGRA 0x80E1
#define GL_UNSIGNED_INT_8_8_8_8_REV 0x8367

#define KC_GL_X11 1
#define KC_GL_MAC 2
#define KC_BUFFERS 3

/* The GL functions that the host and the test helper call. */
typedef struct {
    void (*clearColor)(float r, float g, float b, float a);
    void (*clear)(unsigned mask);
    void (*enable)(unsigned cap);
    void (*disable)(unsigned cap);
    void (*scissor)(int x, int y, int w, int h);
    void (*viewport)(int x, int y, int w, int h);
    void (*flush)(void);
    const char *(*getString)(unsigned name);
    void (*bindFramebuffer)(unsigned target, unsigned fb);
    void (*genFramebuffers)(int n, unsigned *names);
    void (*deleteFramebuffers)(int n, const unsigned *names);
    void (*framebufferTexture2D)(unsigned target, unsigned attachment, unsigned texTarget, unsigned tex, int level);
    void (*genTextures)(int n, unsigned *names);
    void (*deleteTextures)(int n, const unsigned *names);
    void (*bindTexture)(unsigned target, unsigned tex);
    void (*genRenderbuffers)(int n, unsigned *names);
    void (*deleteRenderbuffers)(int n, const unsigned *names);
    void (*bindRenderbuffer)(unsigned target, unsigned rb);
    void (*renderbufferStorage)(unsigned target, unsigned format, int w, int h);
    void (*framebufferRenderbuffer)(unsigned target, unsigned attachment, unsigned rbTarget, unsigned rb);
    unsigned (*checkFramebufferStatus)(unsigned target);
} GlFunctions;

/*
 * What the render thread and the main thread share about the frames of one context on macOS. A frame
 * that waits for the main thread can outlive the context, so both hold a reference.
 */
typedef struct {
#ifndef _WIN32
    _Atomic int references;
    /* 1 while a frame waits for the main thread. */
    _Atomic int waiting;
    /* The IOSurface in the layer. Only compared, never used. */
    _Atomic(void *) shown;
#endif
    int unused;
} KcPace;

typedef struct {
    int kind;
    int major, minor;
    unsigned framebuffer;
    int width, height;
    int depthBits, stencilBits;
    GlFunctions gl;
    /* X11 */
    void *display;
    unsigned long window;
    void *context;
    /* macOS */
    void *cgl;
    void *surfaces[KC_BUFFERS];
    unsigned textures[KC_BUFFERS];
    unsigned depth;
    int next;
    void *frameLayer;
    KcPace *pace;
    /* 1 while this context keeps the display clock running, and the clock at the newest frame. */
    int hasClock;
    long shownTick;
    double shownAt;
} KcGl;

#if defined(__linux__) || defined(__APPLE__)

/* Reads "4.1 Metal - 89.4" or "OpenGL ES 3.2 Mesa" into major and minor. */
static void readVersion(KcGl *gl) {
    const char *text = gl->gl.getString(GL_VERSION);
    gl->major = 0;
    gl->minor = 0;
    if (text == NULL) return;
    while (*text != '\0' && (*text < '0' || *text > '9')) text++;
    sscanf(text, "%d.%d", &gl->major, &gl->minor);
}

/* Finds each GL function with [find]. Returns 0 when one is missing. */
static int loadGl(GlFunctions *gl, void *(*find)(void *library, const char *name), void *library) {
    void **slots = (void **)gl;
    static const char *names[] = {
        "glClearColor", "glClear", "glEnable", "glDisable", "glScissor", "glViewport", "glFlush", "glGetString",
        "glBindFramebuffer", "glGenFramebuffers", "glDeleteFramebuffers", "glFramebufferTexture2D",
        "glGenTextures", "glDeleteTextures", "glBindTexture",
        "glGenRenderbuffers", "glDeleteRenderbuffers", "glBindRenderbuffer", "glRenderbufferStorage",
        "glFramebufferRenderbuffer", "glCheckFramebufferStatus",
    };
    for (size_t i = 0; i < sizeof(names) / sizeof(names[0]); i++) {
        slots[i] = find(library, names[i]);
        if (slots[i] == NULL) return 0;
    }
    return 1;
}

#endif

/* The context that is current on this thread, for glClearForTest. */
static _Thread_local KcGl *current;

#if defined(__linux__)

#define GLX_DOUBLEBUFFER 5
#define GLX_DEPTH_SIZE 12
#define GLX_STENCIL_SIZE 13
#define GLX_DRAWABLE_TYPE 0x8010
#define GLX_RENDER_TYPE 0x8011
#define GLX_X_RENDERABLE 0x8012
#define GLX_RGBA_TYPE 0x8014
#define GLX_WINDOW_BIT 0x00000001
#define GLX_RGBA_BIT 0x00000001

static struct {
    void *x11, *gl;
    void *(*openDisplay)(const char *name);
    int (*closeDisplay)(void *display);
    char *(*displayString)(void *display);
    int (*defaultScreen)(void *display);
    int (*getWindowAttributes)(void *display, unsigned long window, void *attributes);
    unsigned long (*visualId)(void *visual);
    int (*free)(void *data);
    int (*sync)(void *display, int discard);
    int (*flush)(void *display);
    void *(*setErrorHandler)(void *handler);
    void **(*chooseFbConfig)(void *display, int screen, const int *attributes, int *count);
    void *(*visualFromFbConfig)(void *display, void *config);
    int (*fbConfigAttribute)(void *display, void *config, int attribute, int *value);
    void *(*createNewContext)(void *display, void *config, int renderType, void *share, int direct);
    int (*makeContextCurrent)(void *display, unsigned long draw, unsigned long read, void *context);
    void (*destroyContext)(void *display, void *context);
    void (*swapBuffers)(void *display, unsigned long drawable);
    void *(*getProcAddress)(const char *name);
} x;

/* The error handler of Xlib is one for the process, so one thread at a time replaces it. */
static atomic_flag handlerLock = ATOMIC_FLAG_INIT;
static void *guardedDisplay;
static int (*handlerBefore)(void *display, void *event);
static int xErrors;

/* Counts the errors of the guarded display. AWT gets the errors of its own display as before. */
static int countError(void *display, void *event) {
    if (display != guardedDisplay && handlerBefore != NULL) return handlerBefore(display, event);
    xErrors++;
    return 0;
}

static void guardErrors(void *display) {
    kcLock(&handlerLock);
    xErrors = 0;
    guardedDisplay = display;
    *(void **)&handlerBefore = x.setErrorHandler((void *)countError);
}

/* Returns the errors since guardErrors. */
static int unguardErrors(void *display) {
    x.sync(display, 0);
    x.setErrorHandler((void *)handlerBefore);
    int errors = xErrors;
    guardedDisplay = NULL;
    kcUnlock(&handlerLock);
    return errors;
}

static void *findGlx(void *library, const char *name) {
    void *function = dlsym(library, name);
    return function != NULL ? function : x.getProcAddress(name);
}

static int findX11(void) {
    if (x.gl != NULL) return KC_OK;
    x.x11 = dlopen("libX11.so.6", RTLD_NOW | RTLD_LOCAL);
    void *gl = dlopen("libGL.so.1", RTLD_NOW | RTLD_LOCAL);
    if (x.x11 == NULL || gl == NULL) return KC_NO_GL;
#define FIND(field, library, name) if ((*(void **)&x.field = dlsym(library, name)) == NULL) return KC_NO_GL
    FIND(openDisplay, x.x11, "XOpenDisplay");
    FIND(closeDisplay, x.x11, "XCloseDisplay");
    FIND(displayString, x.x11, "XDisplayString");
    FIND(defaultScreen, x.x11, "XDefaultScreen");
    FIND(getWindowAttributes, x.x11, "XGetWindowAttributes");
    FIND(visualId, x.x11, "XVisualIDFromVisual");
    FIND(free, x.x11, "XFree");
    FIND(sync, x.x11, "XSync");
    FIND(flush, x.x11, "XFlush");
    FIND(setErrorHandler, x.x11, "XSetErrorHandler");
    FIND(chooseFbConfig, gl, "glXChooseFBConfig");
    FIND(visualFromFbConfig, gl, "glXGetVisualFromFBConfig");
    FIND(fbConfigAttribute, gl, "glXGetFBConfigAttrib");
    FIND(createNewContext, gl, "glXCreateNewContext");
    FIND(makeContextCurrent, gl, "glXMakeContextCurrent");
    FIND(destroyContext, gl, "glXDestroyContext");
    FIND(swapBuffers, gl, "glXSwapBuffers");
    FIND(getProcAddress, gl, "glXGetProcAddressARB");
#undef FIND
    x.gl = gl;
    return KC_OK;
}

static int loadX11(void) {
    static atomic_flag lock = ATOMIC_FLAG_INIT;
    kcLock(&lock);
    int result = findX11();
    kcUnlock(&lock);
    return result;
}

/* A GLX context on [window], whose display connection of AWT is [awtDisplay]. */
static jlong createX11(unsigned long window, void *awtDisplay, int width, int height, int depthBits, int stencilBits) {
    jint loaded = loadX11();
    if (loaded != KC_OK) return loaded;
    void *display = x.openDisplay(x.displayString(awtDisplay));
    if (display == NULL) return KC_NO_GL;
    // XWindowAttributes starts with six ints, then the Visual pointer.
    void *attributes[32];
    memset(attributes, 0, sizeof(attributes));
    if (x.getWindowAttributes(display, window, attributes) == 0) {
        x.closeDisplay(display);
        return KC_GL_FAILED;
    }
    unsigned long wanted = x.visualId(*(void **)((char *)attributes + 6 * sizeof(int)));
    static const int configAttributes[] = {
        GLX_X_RENDERABLE, 1, GLX_DRAWABLE_TYPE, GLX_WINDOW_BIT, GLX_RENDER_TYPE, GLX_RGBA_BIT, GLX_DOUBLEBUFFER, 1, 0,
    };
    int count = 0;
    void **configs = x.chooseFbConfig(display, x.defaultScreen(display), configAttributes, &count);
    void *config = NULL;
    int fits = 0, depth = 0, stencil = 0;
    for (int i = 0; configs != NULL && i < count; i++) {
        void *info = x.visualFromFbConfig(display, configs[i]);
        // XVisualInfo starts with the Visual pointer, then the visual ID.
        int sameVisual = info != NULL && ((unsigned long *)info)[1] == wanted;
        if (info != NULL) x.free(info);
        if (!sameVisual) continue;
        fits = 1;
        int d = 0, s = 0;
        x.fbConfigAttribute(display, configs[i], GLX_DEPTH_SIZE, &d);
        x.fbConfigAttribute(display, configs[i], GLX_STENCIL_SIZE, &s);
        // The smallest buffers that are large enough.
        if (d < depthBits || s < stencilBits || (config != NULL && d + s >= depth + stencil)) continue;
        config = configs[i];
        depth = d;
        stencil = s;
    }
    if (configs != NULL) x.free(configs);
    if (config == NULL) {
        x.closeDisplay(display);
        return fits ? KC_NO_DEPTH : KC_NO_GL;
    }
    // A failed context would end the process through the default X error handler, so count errors instead.
    guardErrors(display);
    void *context = x.createNewContext(display, config, GLX_RGBA_TYPE, NULL, 1);
    int madeCurrent = context != NULL && x.makeContextCurrent(display, window, window, context);
    if (unguardErrors(display) != 0 || !madeCurrent) {
        if (context != NULL) x.destroyContext(display, context);
        x.closeDisplay(display);
        return KC_GL_FAILED;
    }
    KcGl *gl = (KcGl *)calloc(1, sizeof(KcGl));
    if (gl == NULL || !loadGl(&gl->gl, findGlx, x.gl)) {
        free(gl);
        x.makeContextCurrent(display, 0, 0, NULL);
        x.destroyContext(display, context);
        x.closeDisplay(display);
        return KC_NO_GL;
    }
    gl->kind = KC_GL_X11;
    gl->display = display;
    gl->window = window;
    gl->context = context;
    gl->width = width;
    gl->height = height;
    gl->framebuffer = 0;
    gl->depthBits = depth;
    gl->stencilBits = stencil;
    readVersion(gl);
    current = gl;
    return (jlong)(intptr_t)gl;
}

#endif

#if defined(__APPLE__)

typedef struct { double x, y, width, height; } KcRect;
typedef struct { double x, y; } KcPoint;
typedef struct { double a, b, c, d, tx, ty; } KcTransform;

static struct {
    void *gl, *ioSurface, *cf;
    int (*choosePixelFormat)(const int *attributes, void **format, int *count);
    int (*createContext)(void *format, void *share, void **context);
    int (*releasePixelFormat)(void *format);
    int (*setCurrentContext)(void *context);
    int (*destroyContext)(void *context);
    int (*texImageIoSurface)(void *context, unsigned target, unsigned internalFormat, int w, int h,
                             unsigned format, unsigned type, void *surface, unsigned plane);
    void *(*createSurface)(void *properties);
    int (*isInUse)(void *surface);
    void **widthKey, **heightKey, **bytesPerElementKey, **pixelFormatKey;
    void *(*createDictionary)(void *allocator, long capacity, const void *keyCallBacks, const void *valueCallBacks);
    void (*setValue)(void *dictionary, const void *key, const void *value);
    void *(*createNumber)(void *allocator, long type, const void *value);
    void (*release)(const void *object);
    const void *(*retain)(const void *object);
    const void *keyCallBacks, *valueCallBacks;
    void *msgSend;
    void *(*sel)(const char *name);
    void *(*getClass)(const char *name);
    void (*async)(void *queue, void *context, void (*work)(void *context));
    void *mainQueue;
    int (*createLink)(void **link);
    int (*setLinkCallback)(void *link, int (*tick)(void *, const void *, const void *, uint64_t, uint64_t *, void *), void *context);
    int (*startLink)(void *link);
    int (*stopLink)(void *link);
    double (*now)(void);
} m;

static void *findDl(void *library, const char *name) {
    return dlsym(library, name);
}

static int findMac(void) {
    if (m.gl != NULL) return KC_OK;
    void *gl = dlopen("/System/Library/Frameworks/OpenGL.framework/OpenGL", RTLD_NOW | RTLD_LOCAL);
    m.ioSurface = dlopen("/System/Library/Frameworks/IOSurface.framework/IOSurface", RTLD_NOW | RTLD_LOCAL);
    m.cf = dlopen("/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation", RTLD_NOW | RTLD_LOCAL);
    void *coreVideo = dlopen("/System/Library/Frameworks/CoreVideo.framework/CoreVideo", RTLD_NOW | RTLD_LOCAL);
    if (gl == NULL || m.ioSurface == NULL || m.cf == NULL || coreVideo == NULL) return KC_NO_GL;
#define FIND(field, library, name) if ((*(void **)&m.field = dlsym(library, name)) == NULL) return KC_NO_GL
    FIND(choosePixelFormat, gl, "CGLChoosePixelFormat");
    FIND(createContext, gl, "CGLCreateContext");
    FIND(releasePixelFormat, gl, "CGLReleasePixelFormat");
    FIND(setCurrentContext, gl, "CGLSetCurrentContext");
    FIND(destroyContext, gl, "CGLDestroyContext");
    FIND(texImageIoSurface, gl, "CGLTexImageIOSurface2D");
    FIND(createSurface, m.ioSurface, "IOSurfaceCreate");
    FIND(isInUse, m.ioSurface, "IOSurfaceIsInUse");
    FIND(widthKey, m.ioSurface, "kIOSurfaceWidth");
    FIND(heightKey, m.ioSurface, "kIOSurfaceHeight");
    FIND(bytesPerElementKey, m.ioSurface, "kIOSurfaceBytesPerElement");
    FIND(pixelFormatKey, m.ioSurface, "kIOSurfacePixelFormat");
    FIND(createDictionary, m.cf, "CFDictionaryCreateMutable");
    FIND(setValue, m.cf, "CFDictionarySetValue");
    FIND(createNumber, m.cf, "CFNumberCreate");
    FIND(release, m.cf, "CFRelease");
    FIND(retain, m.cf, "CFRetain");
    FIND(keyCallBacks, m.cf, "kCFTypeDictionaryKeyCallBacks");
    FIND(valueCallBacks, m.cf, "kCFTypeDictionaryValueCallBacks");
    FIND(msgSend, RTLD_DEFAULT, "objc_msgSend");
    FIND(sel, RTLD_DEFAULT, "sel_registerName");
    FIND(getClass, RTLD_DEFAULT, "objc_getClass");
    FIND(async, RTLD_DEFAULT, "dispatch_async_f");
    FIND(mainQueue, RTLD_DEFAULT, "_dispatch_main_q");
    FIND(createLink, coreVideo, "CVDisplayLinkCreateWithActiveCGDisplays");
    FIND(setLinkCallback, coreVideo, "CVDisplayLinkSetOutputCallback");
    FIND(startLink, coreVideo, "CVDisplayLinkStart");
    FIND(stopLink, coreVideo, "CVDisplayLinkStop");
    FIND(now, m.cf, "CFAbsoluteTimeGetCurrent");
#undef FIND
    m.gl = gl;
    return KC_OK;
}

static int loadMac(void) {
    static atomic_flag lock = ATOMIC_FLAG_INIT;
    kcLock(&lock);
    int result = findMac();
    kcUnlock(&lock);
    return result;
}

#define SEND0(receiver, name) ((void *(*)(void *, void *))m.msgSend)(receiver, m.sel(name))
#define SEND1(receiver, name, argument) ((void *(*)(void *, void *, void *))m.msgSend)(receiver, m.sel(name), argument)

static void putNumber(void *dictionary, void **key, int value) {
    void *number = m.createNumber(NULL, 3 /* kCFNumberSInt32Type */, &value);
    m.setValue(dictionary, *key, number);
    m.release(number);
}

static void *newSurface(int width, int height) {
    void *properties = m.createDictionary(NULL, 4, m.keyCallBacks, m.valueCallBacks);
    putNumber(properties, m.widthKey, width);
    putNumber(properties, m.heightKey, height);
    putNumber(properties, m.bytesPerElementKey, 4);
    putNumber(properties, m.pixelFormatKey, 0x42475241 /* 'BGRA' */);
    void *surface = m.createSurface(properties);
    m.release(properties);
    return surface;
}

static void freeSurfaces(KcGl *gl) {
    if (gl->surfaces[0] == NULL) return;
    gl->gl.deleteTextures(KC_BUFFERS, gl->textures);
    for (int i = 0; i < KC_BUFFERS; i++) {
        m.release(gl->surfaces[i]);
        gl->surfaces[i] = NULL;
    }
}

static void attachNext(KcGl *gl) {
    gl->gl.bindFramebuffer(GL_FRAMEBUFFER, gl->framebuffer);
    gl->gl.framebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_RECTANGLE, gl->textures[gl->next], 0);
}

/* Gives [gl] buffers of a new size. When the system has no memory for them, the old buffers stay. */
static int allocate(KcGl *gl, int width, int height) {
    void *surfaces[KC_BUFFERS];
    for (int i = 0; i < KC_BUFFERS; i++) {
        surfaces[i] = newSurface(width, height);
        if (surfaces[i] != NULL) continue;
        while (i > 0) m.release(surfaces[--i]);
        return KC_GL_FAILED;
    }
    freeSurfaces(gl);
    gl->gl.genTextures(KC_BUFFERS, gl->textures);
    for (int i = 0; i < KC_BUFFERS; i++) {
        gl->surfaces[i] = surfaces[i];
        gl->gl.bindTexture(GL_TEXTURE_RECTANGLE, gl->textures[i]);
        m.texImageIoSurface(gl->cgl, GL_TEXTURE_RECTANGLE, GL_RGBA, width, height, GL_BGRA, GL_UNSIGNED_INT_8_8_8_8_REV,
                            surfaces[i], 0);
    }
    gl->gl.bindTexture(GL_TEXTURE_RECTANGLE, 0);
    gl->gl.bindFramebuffer(GL_FRAMEBUFFER, gl->framebuffer);
    if (gl->depthBits != 0) {
        unsigned format = gl->stencilBits != 0 ? GL_DEPTH24_STENCIL8 : gl->depthBits == 16 ? GL_DEPTH_COMPONENT16 : GL_DEPTH_COMPONENT24;
        gl->gl.bindRenderbuffer(GL_RENDERBUFFER, gl->depth);
        gl->gl.renderbufferStorage(GL_RENDERBUFFER, format, width, height);
        gl->gl.framebufferRenderbuffer(GL_FRAMEBUFFER, gl->stencilBits != 0 ? GL_DEPTH_STENCIL_ATTACHMENT : GL_DEPTH_ATTACHMENT,
                                       GL_RENDERBUFFER, gl->depth);
    }
    gl->width = width;
    gl->height = height;
    gl->next = 0;
    attachNext(gl);
    return gl->gl.checkFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE ? KC_OK : KC_GL_FAILED;
}

static void releasePace(KcPace *pace) {
    if (atomic_fetch_sub(&pace->references, 1) == 1) free(pace);
}

/* With no tick for this long, the display sleeps or is gone. Frames go on slowly. */
#define KC_CLOCK_LOST_SECONDS 0.1

/* Counts the refreshes of the display, for every context of the process. It runs while a context shows frames. */
static struct {
    atomic_flag lock;
    void *link;
    int users;
    _Atomic long ticks;
} displayClock = { .lock = ATOMIC_FLAG_INIT };

static int onTick(void *link, const void *now, const void *next, uint64_t flags, uint64_t *flagsOut, void *context) {
    (void)link;
    (void)now;
    (void)next;
    (void)flags;
    (void)flagsOut;
    (void)context;
    atomic_fetch_add(&displayClock.ticks, 1);
    return 0;
}

/* Needs the lock of the displayClock. */
static void startLink(void) {
    if (m.createLink(&displayClock.link) != 0) displayClock.link = NULL;
    if (displayClock.link == NULL) return;
    m.setLinkCallback(displayClock.link, onTick, NULL);
    m.startLink(displayClock.link);
}

/* Needs the lock of the displayClock. */
static void stopLink(void) {
    if (displayClock.link == NULL) return;
    m.stopLink(displayClock.link);
    m.release(displayClock.link);
    displayClock.link = NULL;
}

static void useClock(KcGl *gl) {
    if (gl->hasClock) return;
    gl->hasClock = 1;
    kcLock(&displayClock.lock);
    if (displayClock.users++ == 0) startLink();
    kcUnlock(&displayClock.lock);
}

static void leaveClock(KcGl *gl) {
    if (!gl->hasClock) return;
    gl->hasClock = 0;
    kcLock(&displayClock.lock);
    if (--displayClock.users == 0) stopLink();
    kcUnlock(&displayClock.lock);
}

/* Returns 1 when the display had a refresh since the newest frame of [gl]. */
static int refreshed(KcGl *gl) {
    if (!gl->hasClock || atomic_load(&displayClock.ticks) != gl->shownTick) return 1;
    double waited = m.now() - gl->shownAt;
    if (waited >= 0 && waited < KC_CLOCK_LOST_SECONDS) return 0;
    // The displays can have changed, so a new link starts for the ones that are there now.
    kcLock(&displayClock.lock);
    if (atomic_load(&displayClock.ticks) == gl->shownTick) {
        stopLink();
        startLink();
    }
    kcUnlock(&displayClock.lock);
    return 1;
}

/*
 * Attaches a buffer that the display does not hold. Returns 0 when there is none now: a frame still waits
 * for the main thread, the display had no refresh since the newest frame, or the window server still reads
 * every other buffer.
 */
static int takeFreeBuffer(KcGl *gl) {
    if (atomic_load(&gl->pace->waiting) || !refreshed(gl)) return 0;
    void *shown = atomic_load(&gl->pace->shown);
    for (int i = 0; i < KC_BUFFERS; i++) {
        int candidate = (gl->next + i) % KC_BUFFERS;
        if (gl->surfaces[candidate] == shown || m.isInUse(gl->surfaces[candidate])) continue;
        gl->next = candidate;
        attachNext(gl);
        return 1;
    }
    return 0;
}

/* Frees the context and everything in [gl]. */
static void destroyMac(KcGl *gl) {
    leaveClock(gl);
    m.setCurrentContext(gl->cgl);
    freeSurfaces(gl);
    gl->gl.deleteFramebuffers(1, &gl->framebuffer);
    if (gl->depth != 0) gl->gl.deleteRenderbuffers(1, &gl->depth);
    m.setCurrentContext(NULL);
    m.destroyContext(gl->cgl);
    m.release(gl->frameLayer);
    releasePace(gl->pace);
    free(gl);
}

static void *newContext(int profile) {
    const int attributes[] = { 99 /* kCGLPFAOpenGLProfile */, profile, 73 /* kCGLPFAAccelerated */,
                               96 /* kCGLPFAAllowOfflineRenderers */, 0 };
    void *format = NULL;
    int count = 0;
    m.choosePixelFormat(attributes, &format, &count);
    if (format == NULL) return NULL;
    void *context = NULL;
    m.createContext(format, NULL, &context);
    m.releasePixelFormat(format);
    return context;
}

/* A CGL context that draws for the layer [frameLayer]. */
static jlong createMac(void *frameLayer, int width, int height, int depthBits, int stencilBits) {
    jint loaded = loadMac();
    if (loaded != KC_OK) return loaded;
    void *context = newContext(0x4100 /* GL4 core */);
    if (context == NULL) context = newContext(0x3200 /* 3.2 core */);
    if (context == NULL) return KC_NO_GL;
    m.setCurrentContext(context);
    KcGl *gl = (KcGl *)calloc(1, sizeof(KcGl));
    KcPace *pace = (KcPace *)calloc(1, sizeof(KcPace));
    if (gl == NULL || pace == NULL || !loadGl(&gl->gl, findDl, m.gl)) {
        free(gl);
        free(pace);
        m.setCurrentContext(NULL);
        m.destroyContext(context);
        return KC_NO_GL;
    }
    gl->kind = KC_GL_MAC;
    gl->cgl = context;
    gl->frameLayer = (void *)m.retain(frameLayer);
    gl->gl.genFramebuffers(1, &gl->framebuffer);
    // A stencil buffer comes with a depth buffer in one format.
    gl->depthBits = stencilBits != 0 ? 24 : depthBits;
    gl->stencilBits = stencilBits != 0 ? 8 : 0;
    if (gl->depthBits != 0) gl->gl.genRenderbuffers(1, &gl->depth);
    atomic_store(&pace->references, 1);
    gl->pace = pace;
    readVersion(gl);
    jint result = allocate(gl, width, height);
    if (result != KC_OK) {
        destroyMac(gl);
        return result;
    }
    current = gl;
    return (jlong)(intptr_t)gl;
}

/* A frame for the main thread: the layer shows [surface] at the bounds of its superlayer. */
typedef struct {
    void *frameLayer;
    void *surface;
    KcPace *pace;
} FrameChange;

static void showFrame(void *context) {
    FrameChange *change = (FrameChange *)context;
    void *transaction = m.getClass("CATransaction");
    SEND0(transaction, "begin");
    ((void (*)(void *, void *, jboolean))m.msgSend)(transaction, m.sel("setDisableActions:"), 1);
    void *superlayer = SEND0(change->frameLayer, "superlayer");
    if (superlayer != NULL) {
        KcRect bounds;
#if defined(__x86_64__)
        void *stret = dlsym(RTLD_DEFAULT, "objc_msgSend_stret");
        ((void (*)(KcRect *, void *, void *))stret)(&bounds, superlayer, m.sel("bounds"));
#else
        bounds = ((KcRect(*)(void *, void *))m.msgSend)(superlayer, m.sel("bounds"));
#endif
        KcRect own = { 0, 0, bounds.width, bounds.height };
        KcPoint centre = { bounds.width / 2, bounds.height / 2 };
        ((void (*)(void *, void *, KcRect))m.msgSend)(change->frameLayer, m.sel("setBounds:"), own);
        ((void (*)(void *, void *, KcPoint))m.msgSend)(change->frameLayer, m.sel("setPosition:"), centre);
    }
    SEND1(change->frameLayer, "setContents:", change->surface);
    SEND0(transaction, "commit");
    atomic_store(&change->pace->shown, change->surface);
    atomic_store(&change->pace->waiting, 0);
    releasePace(change->pace);
    m.release(change->surface);
    m.release(change->frameLayer);
    free(change);
}

static jint presentMac(KcGl *gl) {
    gl->gl.flush();
    FrameChange *change = (FrameChange *)malloc(sizeof(FrameChange));
    if (change == NULL) return KC_GL_FAILED;
    change->frameLayer = (void *)m.retain(gl->frameLayer);
    change->surface = (void *)m.retain(gl->surfaces[gl->next]);
    change->pace = gl->pace;
    atomic_fetch_add(&gl->pace->references, 1);
    atomic_store(&gl->pace->waiting, 1);
    m.async(m.mainQueue, change, showFrame);
    useClock(gl);
    gl->shownTick = atomic_load(&displayClock.ticks);
    gl->shownAt = m.now();
    return KC_OK;
}

#endif

/*
 * Creates a context. On Linux [handle] is the X11 window and [display] the Display of AWT. On macOS
 * [handle] is the frame layer of layerCreate. Returns a context address, or a KC_ code below zero.
 */
KC_EXPORT jlong KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_glCreate(
    JNIEnv *env, jclass cls, jlong handle, jlong display, jint width, jint height, jint depthBits, jint stencilBits) {
    (void)env;
    (void)cls;
#if defined(__linux__)
    return createX11((unsigned long)handle, (void *)(intptr_t)display, width, height, depthBits, stencilBits);
#elif defined(__APPLE__)
    (void)display;
    return createMac((void *)(intptr_t)handle, width, height, depthBits, stencilBits);
#else
    (void)handle;
    (void)display;
    (void)width;
    (void)height;
    (void)depthBits;
    (void)stencilBits;
    return KC_NO_GL;
#endif
}

/* 0: framebuffer, 1: major version, 2: minor version, 3: depth bits, 4: stencil bits. */
KC_EXPORT jint KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_glInfo(
    JNIEnv *env, jclass cls, jlong address, jint what) {
    (void)env;
    (void)cls;
    KcGl *gl = (KcGl *)(intptr_t)address;
    switch (what) {
        case 0: return (jint)gl->framebuffer;
        case 1: return gl->major;
        case 2: return gl->minor;
        case 3: return gl->depthBits;
        default: return gl->stencilBits;
    }
}

KC_EXPORT jint KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_glMakeCurrent(
    JNIEnv *env, jclass cls, jlong address) {
    (void)env;
    (void)cls;
    KcGl *gl = (KcGl *)(intptr_t)address;
    current = gl;
#if defined(__linux__)
    return x.makeContextCurrent(gl->display, gl->window, gl->window, gl->context) ? KC_OK : KC_GL_FAILED;
#elif defined(__APPLE__)
    return m.setCurrentContext(gl->cgl) == 0 ? KC_OK : KC_GL_FAILED;
#else
    (void)gl;
    return KC_NO_GL;
#endif
}

KC_EXPORT jint KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_glResize(
    JNIEnv *env, jclass cls, jlong address, jint width, jint height) {
    (void)env;
    (void)cls;
    KcGl *gl = (KcGl *)(intptr_t)address;
#if defined(__APPLE__)
    return allocate(gl, width, height);
#else
    // The window resizes its own framebuffer.
    gl->width = width;
    gl->height = height;
    return KC_OK;
#endif
}

/* Returns 1 when the client can draw a frame now, and 0 while the display holds every buffer. The context is current. */
KC_EXPORT jint KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_glCanDraw(
    JNIEnv *env, jclass cls, jlong address) {
    (void)env;
    (void)cls;
#if defined(__APPLE__)
    return takeFreeBuffer((KcGl *)(intptr_t)address);
#else
    // On X11 the swap waits for the display.
    (void)address;
    return 1;
#endif
}

/* No frame came for a while. Stops the display clock until the next frame. */
KC_EXPORT void KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_glRest(
    JNIEnv *env, jclass cls, jlong address) {
    (void)env;
    (void)cls;
#if defined(__APPLE__)
    leaveClock((KcGl *)(intptr_t)address);
#else
    (void)address;
#endif
}

KC_EXPORT jint KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_glPresent(
    JNIEnv *env, jclass cls, jlong address) {
    (void)env;
    (void)cls;
    KcGl *gl = (KcGl *)(intptr_t)address;
#if defined(__linux__)
    x.swapBuffers(gl->display, gl->window);
    // Without a DRI driver, as on Xvfb, the swap is an X request in the buffer of this connection.
    x.flush(gl->display);
    return KC_OK;
#elif defined(__APPLE__)
    return presentMac(gl);
#else
    (void)gl;
    return KC_NO_GL;
#endif
}

KC_EXPORT void KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_glDestroy(
    JNIEnv *env, jclass cls, jlong address) {
    (void)env;
    (void)cls;
    KcGl *gl = (KcGl *)(intptr_t)address;
    if (gl == NULL) return;
    if (current == gl) current = NULL;
#if defined(__linux__)
    x.makeContextCurrent(gl->display, 0, 0, NULL);
    x.destroyContext(gl->display, gl->context);
    x.closeDisplay(gl->display);
    free(gl);
#elif defined(__APPLE__)
    destroyMac(gl);
#else
    free(gl);
#endif
}

/*
 * Two layers for AWT on macOS: a container that AWT places over the canvas, and in it a frame layer
 * that is flipped, because GL rows go from the bottom up and IOSurface rows from the top down.
 * Returns the container. The frame layer is its first sublayer. 0 on another system.
 */
KC_EXPORT jlong KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_layerCreate(JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
#if defined(__APPLE__)
    if (loadMac() != KC_OK) return KC_NO_GL;
    void *layerClass = m.getClass("CALayer");
    void *container = SEND0(SEND0(layerClass, "alloc"), "init");
    void *frame = SEND0(SEND0(layerClass, "alloc"), "init");
    KcTransform flip = { 1, 0, 0, -1, 0, 0 };
    ((void (*)(void *, void *, KcTransform))m.msgSend)(frame, m.sel("setAffineTransform:"), flip);
    SEND1(container, "addSublayer:", frame);
    m.release(frame);
    return (jlong)(intptr_t)container;
#else
    return KC_NO_GL;
#endif
}

/* The frame layer of a container of layerCreate. */
KC_EXPORT jlong KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_layerFrame(
    JNIEnv *env, jclass cls, jlong container) {
    (void)env;
    (void)cls;
#if defined(__APPLE__)
    return (jlong)(intptr_t)SEND0(SEND0((void *)(intptr_t)container, "sublayers"), "firstObject");
#else
    (void)container;
    return 0;
#endif
}

KC_EXPORT void KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_layerRelease(
    JNIEnv *env, jclass cls, jlong container) {
    (void)env;
    (void)cls;
#if defined(__APPLE__)
    if (container != 0) m.release((void *)(intptr_t)container);
#else
    (void)container;
#endif
}

/*
 * Clears the rectangle (x, y, w, h) of the framebuffer of the context that is current on this thread
 * to [rgb], in GL coordinates. Tests and samples use it, because the JVM has no GL binding.
 */
KC_EXPORT jint KC_CALL Java_io_github_yuroyami_kitecanvas_surface_NativeBridge_glClearForTest(
    JNIEnv *env, jclass cls, jint x0, jint y0, jint w, jint h, jint rgb) {
    (void)env;
    (void)cls;
    KcGl *gl = current;
    if (gl == NULL || gl->gl.clear == NULL) return KC_NO_GL;
    gl->gl.bindFramebuffer(GL_FRAMEBUFFER, gl->framebuffer);
    gl->gl.viewport(0, 0, gl->width, gl->height);
    gl->gl.enable(GL_SCISSOR_TEST);
    gl->gl.scissor(x0, y0, w, h);
    gl->gl.clearColor(((rgb >> 16) & 0xFF) / 255.0f, ((rgb >> 8) & 0xFF) / 255.0f, (rgb & 0xFF) / 255.0f, 1.0f);
    gl->gl.clear(GL_COLOR_BUFFER_BIT);
    gl->gl.disable(GL_SCISSOR_TEST);
    return KC_OK;
}
