//go:build android

package main

/*
#include <stdlib.h>
#include <jni.h>

// The shims are inlined here to avoid a .c file at the root: GOOS=linux CGO_ENABLED=0
// CI would fail with "C source files not allowed when not using cgo".
// The Go side only encodes/decodes strings and never calls back into Java, so no jclass cache is needed.
static jstring lumen_jstr(JNIEnv *env, const char *s) {
	if (s == NULL) s = "";
	return (*env)->NewStringUTF(env, s);
}
static const char *lumen_getstr(JNIEnv *env, jstring s) {
	if (s == NULL) return "";
	return (*env)->GetStringUTFChars(env, s, NULL);
}
static void lumen_putstr(JNIEnv *env, jstring s, const char *p) {
	if (s != NULL && p != NULL) (*env)->ReleaseStringUTFChars(env, s, p);
}
static jsize lumen_arrlen(JNIEnv *env, jintArray a) {
	return (*env)->GetArrayLength(env, a);
}
static jint *lumen_getints(JNIEnv *env, jintArray a) {
	return (*env)->GetIntArrayElements(env, a, NULL);
}
static void lumen_putints(JNIEnv *env, jintArray a, jint *p) {
	if (a != NULL && p != NULL) (*env)->ReleaseIntArrayElements(env, a, p, JNI_ABORT);
}
*/
import "C"

import (
	"fmt"
	"strings"
	"unsafe"

	"lumen/engine"
)

/*
The JNI surface is small, fully synchronous and makes no Java callbacks:

  nativeStart(tunFd, mtu, mode, profileJson, udpFd, tcpFds, override, rank) -> "" when started, otherwise the error reason
  nativeStop()      -> closes the current tunnel
  nativeState()     -> {"phase":"connected","code":2,"info":"..."}
  nativeLogs()      -> log lines since the previous poll
  nativeStats()     -> "up|down" byte counters
  nativeProbe(profileJson, udpFd, tcpFds, budgetMs, mode) -> probe JSON (rank / mtu / results)
  nativeRotate()    -> "" when the current tunnel was interrupted, otherwise the error reason
  nativeRegister()  -> new profile JSON, or "ERR: ..." on failure
  nativeKeyPair()   -> base64 private/public key pair, or "ERR: ..." on failure
  nativeWgFds()     -> "fd4|fd6" for VpnService.protect()
  nativeLastGood()  -> last successful gateway IP:port

udpFd / tcpFds must be sockets already protected by the app (-1 / empty means absent):
Android VpnService captures all traffic, so the tunnel sockets must be protected first,
otherwise handshake packets would be swallowed by our own TUN. tcpFds is a pool of fresh
unconnected sockets, one consumed per H2 dial.
*/

func jstrOut(env unsafe.Pointer, s string) C.jstring {
	cs := C.CString(s)
	defer C.free(unsafe.Pointer(cs))
	return C.lumen_jstr((*C.JNIEnv)(env), cs)
}

func jstrIn(env unsafe.Pointer, s C.jstring) (string, func()) {
	e := (*C.JNIEnv)(env)
	p := C.lumen_getstr(e, s)
	return C.GoString(p), func() { C.lumen_putstr(e, s, p) }
}

func jintArrayIn(env unsafe.Pointer, arr C.jintArray) []int {
	if arr == 0 {
		return nil
	}
	e := (*C.JNIEnv)(env)
	n := int(C.lumen_arrlen(e, arr))
	if n <= 0 {
		return []int{}
	}
	p := C.lumen_getints(e, arr)
	if p == nil {
		return []int{}
	}
	defer C.lumen_putints(e, arr, p)
	raw := unsafe.Slice((*C.jint)(unsafe.Pointer(p)), n)
	out := make([]int, n)
	for i, v := range raw {
		out[i] = int(v)
	}
	return out
}

//export Java_com_lumen_network_core_GoEngine_nativeStart
func Java_com_lumen_network_core_GoEngine_nativeStart(env unsafe.Pointer, cls C.jobject,
	fd C.jint, mtu C.jint, mode C.jstring, profile C.jstring,
	udpFd C.jint, tcpFds C.jintArray, override C.jstring, rank C.jstring) C.jstring {

	modeStr, freeMode := jstrIn(env, mode)
	defer freeMode()
	profileStr, freeProfile := jstrIn(env, profile)
	defer freeProfile()
	overrideStr, freeOverride := jstrIn(env, override)
	defer freeOverride()
	rankStr, freeRank := jstrIn(env, rank)
	defer freeRank()

	err := engine.Start(int(fd), int(mtu), strings.ToLower(strings.TrimSpace(modeStr)),
		profileStr, strings.TrimSpace(overrideStr), int(udpFd), jintArrayIn(env, tcpFds), rankStr)
	if err != nil {
		return jstrOut(env, err.Error())
	}
	return jstrOut(env, "")
}

//export Java_com_lumen_network_core_GoEngine_nativeStop
func Java_com_lumen_network_core_GoEngine_nativeStop(env unsafe.Pointer, cls C.jobject) {
	engine.Stop()
}

//export Java_com_lumen_network_core_GoEngine_nativeState
func Java_com_lumen_network_core_GoEngine_nativeState(env unsafe.Pointer, cls C.jobject) C.jstring {
	return jstrOut(env, engine.Status())
}

//export Java_com_lumen_network_core_GoEngine_nativeLogs
func Java_com_lumen_network_core_GoEngine_nativeLogs(env unsafe.Pointer, cls C.jobject) C.jstring {
	return jstrOut(env, engine.Logs())
}

//export Java_com_lumen_network_core_GoEngine_nativeStats
func Java_com_lumen_network_core_GoEngine_nativeStats(env unsafe.Pointer, cls C.jobject) C.jstring {
	up, down := engine.Stats()
	return jstrOut(env, fmt.Sprintf("%d|%d", up, down))
}

//export Java_com_lumen_network_core_GoEngine_nativeLastGood
func Java_com_lumen_network_core_GoEngine_nativeLastGood(env unsafe.Pointer, cls C.jobject) C.jstring {
	return jstrOut(env, engine.LastGood())
}

//export Java_com_lumen_network_core_GoEngine_nativeProbe
func Java_com_lumen_network_core_GoEngine_nativeProbe(env unsafe.Pointer, cls C.jobject,
	profile C.jstring, udpFd C.jint, tcpFds C.jintArray, budgetMs C.jint, mode C.jstring) C.jstring {
	profileStr, freeProfile := jstrIn(env, profile)
	defer freeProfile()
	modeStr, freeMode := jstrIn(env, mode)
	defer freeMode()
	raw, err := engine.Probe(profileStr, int(udpFd), jintArrayIn(env, tcpFds), int(budgetMs), modeStr)
	if err != nil {
		return jstrOut(env, "ERR: "+err.Error())
	}
	return jstrOut(env, raw)
}

//export Java_com_lumen_network_core_GoEngine_nativeRotate
func Java_com_lumen_network_core_GoEngine_nativeRotate(env unsafe.Pointer, cls C.jobject) C.jstring {
	if engine.Rotate() {
		return jstrOut(env, "")
	}
	return jstrOut(env, "no tunnel is running")
}

//export Java_com_lumen_network_core_GoEngine_nativeRegister
func Java_com_lumen_network_core_GoEngine_nativeRegister(env unsafe.Pointer, cls C.jobject) C.jstring {
	// Registration involves two HTTPS round trips; Kotlin must call it on an IO thread
	profile, err := engine.Register()
	if err != nil {
		return jstrOut(env, "ERR: "+err.Error())
	}
	return jstrOut(env, profile)
}

//export Java_com_lumen_network_core_GoEngine_nativeKeyPair
func Java_com_lumen_network_core_GoEngine_nativeKeyPair(env unsafe.Pointer, cls C.jobject) C.jstring {
	pair, err := engine.KeyPairBase64()
	if err != nil {
		return jstrOut(env, "ERR: "+err.Error())
	}
	return jstrOut(env, pair)
}

//export Java_com_lumen_network_core_GoEngine_nativeWgFds
func Java_com_lumen_network_core_GoEngine_nativeWgFds(env unsafe.Pointer, cls C.jobject) C.jstring {
	fd4, fd6 := engine.WgFds()
	return jstrOut(env, fmt.Sprintf("%d|%d", fd4, fd6))
}

//export Java_com_lumen_network_core_GoEngine_nativeWgStartIO
func Java_com_lumen_network_core_GoEngine_nativeWgStartIO(env unsafe.Pointer, cls C.jobject) C.jstring {
	if err := engine.WgStartIO(); err != nil {
		return jstrOut(env, "ERR: "+err.Error())
	}
	return jstrOut(env, "")
}

// main is provided by main.go: jni.go is only compiled for the android target,
// so `go vet ./...` on ubuntu CI does not fail due to a missing jni.h.
