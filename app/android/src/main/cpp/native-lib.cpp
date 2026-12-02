// JNI-Brücke zu nodejs-mobile (libnode.so). Nach dem Muster des offiziellen Samples:
// argv muss in EINEM zusammenhängenden Speicherblock liegen; stdout/stderr → logcat.
#include <jni.h>
#include <string>
#include <vector>
#include <cstring>
#include <cstdlib>
#include <pthread.h>
#include <unistd.h>
#include <android/log.h>
#include "node.h"

static int pipe_stdout[2], pipe_stderr[2];
static pthread_t thread_stdout, thread_stderr;

static void *log_thread(void *arg) {
    int fd = *(int *) arg;
    int prio = (fd == pipe_stderr[0]) ? ANDROID_LOG_ERROR : ANDROID_LOG_INFO;
    char buf[2048];
    ssize_t n;
    while ((n = read(fd, buf, sizeof buf - 1)) > 0) {
        if (buf[n - 1] == '\n') --n;
        buf[n] = 0;
        __android_log_write(prio, "NODEJS", buf);
    }
    return nullptr;
}

static void start_redirect() {
    setvbuf(stdout, nullptr, _IOLBF, 0);
    setvbuf(stderr, nullptr, _IONBF, 0);
    pipe(pipe_stdout); pipe(pipe_stderr);
    dup2(pipe_stdout[1], STDOUT_FILENO);
    dup2(pipe_stderr[1], STDERR_FILENO);
    pthread_create(&thread_stdout, nullptr, log_thread, &pipe_stdout[0]);
    pthread_create(&thread_stderr, nullptr, log_thread, &pipe_stderr[0]);
    pthread_detach(thread_stdout); pthread_detach(thread_stderr);
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_waremake_app_node_NodeService_startNodeWithArguments(JNIEnv *env, jobject, jobjectArray jargs) {
    jsize argc = env->GetArrayLength(jargs);
    std::vector<std::string> args;
    size_t total = 0;
    for (jsize i = 0; i < argc; i++) {
        auto js = (jstring) env->GetObjectArrayElement(jargs, i);
        const char *s = env->GetStringUTFChars(js, nullptr);
        args.emplace_back(s);
        total += strlen(s) + 1;
        env->ReleaseStringUTFChars(js, s);
    }
    char *block = (char *) calloc(total, 1);
    std::vector<char *> argv(argc);
    char *p = block;
    for (jsize i = 0; i < argc; i++) {
        memcpy(p, args[i].c_str(), args[i].size() + 1);
        argv[i] = p;
        p += args[i].size() + 1;
    }
    start_redirect();
    // Blockiert, solange Node läuft.
    return node::Start(argc, argv.data());
}
