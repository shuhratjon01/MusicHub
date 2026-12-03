#include <jni.h>

#include <cstdint>
#include <exception>
#include <string>
#include <vector>

#include "audio_fx.h"
#include "cache.h"
#include "http_client.h"
#include "innertube.h"
#include "log.h"
#include "stream_session.h"

#define NB_EXPORT __attribute__((visibility("default")))

namespace {

// jstring (UTF-16) -> корректный UTF-8 (в отличие от GetStringUTFChars, не ломает эмодзи)
std::string toUtf8(JNIEnv* env, jstring js) {
    std::string out;
    if (!js) return out;
    const jchar* c = env->GetStringChars(js, nullptr);
    const jsize len = env->GetStringLength(js);
    for (jsize i = 0; i < len; ++i) {
        uint32_t cp = c[i];
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < len && c[i + 1] >= 0xDC00 && c[i + 1] <= 0xDFFF) {
            cp = 0x10000 + ((cp - 0xD800) << 10) + (c[i + 1] - 0xDC00);
            ++i;
        }
        if (cp < 0x80) {
            out.push_back(static_cast<char>(cp));
        } else if (cp < 0x800) {
            out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else if (cp < 0x10000) {
            out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else {
            out.push_back(static_cast<char>(0xF0 | (cp >> 18)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        }
    }
    env->ReleaseStringChars(js, c);
    return out;
}

// Весь наш JSON — чистый ASCII, поэтому NewStringUTF безопасен
jstring asciiToJava(JNIEnv* env, const std::string& s) { return env->NewStringUTF(s.c_str()); }

void throwIo(JNIEnv* env, const std::string& msg) {
    std::string safe;
    for (char c : msg) safe.push_back((c >= 32 && c < 127) ? c : '?');
    jclass cls = env->FindClass("java/io/IOException");
    if (cls) env->ThrowNew(cls, safe.c_str());
}

const char* kErr = "{\"ok\":false,\"error\":\"Native exception\"}";

jboolean nInit(JNIEnv* env, jclass, jstring cacheDir, jstring caBundle, jstring hl, jstring gl, jlong maxBytes) {
    try {
        nb::Http::init(toUtf8(env, caBundle));
        nb::DiskCache::init(toUtf8(env, cacheDir), maxBytes);
        nb::InnerTube::configure(toUtf8(env, hl), toUtf8(env, gl));
        return JNI_TRUE;
    } catch (...) {
        return JNI_FALSE;
    }
}

jstring nSearch(JNIEnv* env, jclass, jstring query, jstring continuation) {
    try {
        return asciiToJava(env, nb::InnerTube::search(toUtf8(env, query), toUtf8(env, continuation)));
    } catch (...) {
        return asciiToJava(env, kErr);
    }
}

jstring nHome(JNIEnv* env, jclass) {
    try {
        return asciiToJava(env, nb::InnerTube::home());
    } catch (...) {
        return asciiToJava(env, kErr);
    }
}

jlong openStreamImpl(JNIEnv* env, jstring videoId, bool bulk) {
    try {
        std::string err;
        int64_t h = nb::StreamRegistry::open(toUtf8(env, videoId), err, bulk);
        if (h == 0) {
            throwIo(env, "Cannot open stream: " + err);
            return 0;
        }
        return h;
    } catch (const std::exception& e) {
        throwIo(env, std::string("Native error: ") + e.what());
        return 0;
    }
}

jlong nOpenStream(JNIEnv* env, jclass, jstring videoId) { return openStreamImpl(env, videoId, false); }
jlong nOpenDownloadStream(JNIEnv* env, jclass, jstring videoId) { return openStreamImpl(env, videoId, true); }

jlong nStreamLength(JNIEnv*, jclass, jlong handle) {
    auto s = nb::StreamRegistry::get(handle);
    return s ? s->length() : -1;
}

jint nReadStream(JNIEnv* env, jclass, jlong handle, jlong position, jbyteArray arr, jint offset, jint length) {
    auto s = nb::StreamRegistry::get(handle);
    if (!s || length <= 0) return -1;
    thread_local std::vector<uint8_t> tmp;
    if (tmp.size() < static_cast<size_t>(length)) tmp.resize(static_cast<size_t>(length));
    int64_t n = 0;
    try {
        n = s->read(position, tmp.data(), length);
    } catch (...) {
        return -1;
    }
    if (n > 0) env->SetByteArrayRegion(arr, offset, static_cast<jsize>(n), reinterpret_cast<const jbyte*>(tmp.data()));
    return static_cast<jint>(n);
}

void nCloseStream(JNIEnv*, jclass, jlong handle) { nb::StreamRegistry::close(handle); }

jlong nCacheSize(JNIEnv*, jclass) { return nb::DiskCache::sizeBytes(); }
void nClearCache(JNIEnv*, jclass) { nb::DiskCache::clear(); }

void nFxConfigure(JNIEnv*, jclass, jint sampleRate, jint channels) { nb::AudioFx::get().configure(sampleRate, channels); }
void nFxReset(JNIEnv*, jclass) { nb::AudioFx::get().reset(); }
void nFxSetBass(JNIEnv*, jclass, jfloat db) { nb::AudioFx::get().setBassDb(db); }

void nFxProcess(JNIEnv* env, jclass, jobject buffer, jint sizeBytes) {
    void* addr = env->GetDirectBufferAddress(buffer);
    if (!addr || sizeBytes <= 0) return;
    nb::AudioFx::get().process(static_cast<int16_t*>(addr), static_cast<size_t>(sizeBytes) / sizeof(int16_t));
}

void nFxBands(JNIEnv* env, jclass, jfloatArray out) {
    jsize n = env->GetArrayLength(out);
    std::vector<float> tmp(static_cast<size_t>(n));
    nb::AudioFx::get().getBands(tmp.data(), n);
    env->SetFloatArrayRegion(out, 0, n, tmp.data());
}

void nLogAdd(JNIEnv* env, jclass, jstring msg) { nb::Log::add('I', toUtf8(env, msg)); }
void nLogAddErr(JNIEnv* env, jclass, jstring msg) { nb::Log::add('E', toUtf8(env, msg)); }
void nLogClear(JNIEnv*, jclass) { nb::Log::clear(); }
// Возвращаем UTF-8 байты (в логе может быть кириллица/эмодзи), Kotlin декодирует сам
jbyteArray nLogDump(JNIEnv* env, jclass) {
    std::string s = nb::Log::dump();
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(s.size()));
    if (arr && !s.empty()) env->SetByteArrayRegion(arr, 0, static_cast<jsize>(s.size()), reinterpret_cast<const jbyte*>(s.data()));
    return arr;
}

const JNINativeMethod kMethods[] = {
    {"nativeLogAdd", "(Ljava/lang/String;)V", (void*)nLogAdd},
    {"nativeLogError", "(Ljava/lang/String;)V", (void*)nLogAddErr},
    {"nativeLogClear", "()V", (void*)nLogClear},
    {"nativeLogDump", "()[B", (void*)nLogDump},
    {"nativeInit", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;J)Z", (void*)nInit},
    {"nativeSearch", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", (void*)nSearch},
    {"nativeHome", "()Ljava/lang/String;", (void*)nHome},
    {"nativeOpenStream", "(Ljava/lang/String;)J", (void*)nOpenStream},
    {"nativeOpenDownloadStream", "(Ljava/lang/String;)J", (void*)nOpenDownloadStream},
    {"nativeStreamLength", "(J)J", (void*)nStreamLength},
    {"nativeReadStream", "(JJ[BII)I", (void*)nReadStream},
    {"nativeCloseStream", "(J)V", (void*)nCloseStream},
    {"nativeCacheSize", "()J", (void*)nCacheSize},
    {"nativeClearCache", "()V", (void*)nClearCache},
    {"nativeFxConfigure", "(II)V", (void*)nFxConfigure},
    {"nativeFxReset", "()V", (void*)nFxReset},
    {"nativeFxSetBass", "(F)V", (void*)nFxSetBass},
    {"nativeFxProcess", "(Ljava/nio/ByteBuffer;I)V", (void*)nFxProcess},
    {"nativeFxBands", "([F)V", (void*)nFxBands},
};

}  // namespace

extern "C" NB_EXPORT jint JNI_OnLoad(JavaVM* vm, void*) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    jclass cls = env->FindClass("com/nativebeat/app/data/NativeBridge");
    if (!cls) return JNI_ERR;
    if (env->RegisterNatives(cls, kMethods, sizeof(kMethods) / sizeof(kMethods[0])) != JNI_OK) return JNI_ERR;
    return JNI_VERSION_1_6;
}
