// SMP Web: LeviLauncher modi. Java qismini (SmpWeb.java) ishga tushiradi.
#include <jni.h>
#include <pl/Mod.hpp>

#include "dex.h" // yig'ish paytida SmpWeb.java dan yaratiladi

namespace smpweb {

static bool startJava(JavaVM* vm) {
    if (!vm) return false;
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        if (vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return false;
    }
    jobject buffer = env->NewDirectByteBuffer(classes_dex, classes_dex_len);
    jclass loaderClass = env->FindClass("java/lang/ClassLoader");
    jobject parent = env->CallStaticObjectMethod(
        loaderClass, env->GetStaticMethodID(loaderClass, "getSystemClassLoader", "()Ljava/lang/ClassLoader;"));
    jclass dexClass = env->FindClass("dalvik/system/InMemoryDexClassLoader");
    jobject loader = env->NewObject(
        dexClass, env->GetMethodID(dexClass, "<init>", "(Ljava/nio/ByteBuffer;Ljava/lang/ClassLoader;)V"), buffer, parent);
    jstring name = env->NewStringUTF("smp.web.SmpWeb");
    auto main = static_cast<jclass>(env->CallObjectMethod(
        loader, env->GetMethodID(loaderClass, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;"), name));
    if (env->ExceptionCheck() || !main) {
        env->ExceptionDescribe();
        env->ExceptionClear();
        return false;
    }
    env->CallStaticVoidMethod(main, env->GetStaticMethodID(main, "start", "()V"));
    if (env->ExceptionCheck()) {
        env->ExceptionDescribe();
        env->ExceptionClear();
        return false;
    }
    return true;
}

class SmpWeb {
public:
    static SmpWeb& instance() {
        static SmpWeb mod;
        return mod;
    }
    SmpWeb() : mSelf(*ll::mod::NativeMod::current()) {}

    bool load() { return true; }
    bool enable() { return startJava(mSelf.getJavaVM()); }
    bool disable() { return true; }
    bool unload() { return true; }

private:
    ll::mod::NativeMod& mSelf;
};

} // namespace smpweb

PL_REGISTER_MOD(smpweb::SmpWeb, smpweb::SmpWeb::instance())
