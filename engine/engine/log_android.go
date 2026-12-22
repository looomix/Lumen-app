//go:build android

package engine

/*
#include <android/log.h>
#include <stdlib.h>

static void lumen_logi(const char *s) {
	__android_log_print(ANDROID_LOG_INFO, "LumenGo", "%s", s);
}
*/
import "C"

import "unsafe"

// platformLog also writes logs to logcat on Android (tag LumenGo),
// so the engine state can be inspected with adb without the app UI.
func platformLog(line string) {
	cs := C.CString(line)
	defer C.free(unsafe.Pointer(cs))
	C.lumen_logi(cs)
}
