/* SPDX-License-Identifier: Apache-2.0
 *
 * Copyright © 2017-2021 Jason A. Donenfeld <Jason@zx2c4.com>. All Rights Reserved.
 */

#include <jni.h>
#include <stdlib.h>
#include <string.h>

struct go_string { const char *str; long n; };
extern int wgTurnOn(struct go_string ifname, int tun_fd, struct go_string settings);
extern void wgTurnOff(int handle);
extern int wgGetSocketV4(int handle);
extern int wgGetSocketV6(int handle);
extern char *wgGetConfig(int handle);
extern char *wgVersion();

JNIEXPORT jint JNICALL Java_com_wireguard_android_backend_GoBackend_wgTurnOn(JNIEnv *env, jclass c, jstring ifname, jint tun_fd, jstring settings)
{
	const char *ifname_str = (*env)->GetStringUTFChars(env, ifname, 0);
	size_t ifname_len = (*env)->GetStringUTFLength(env, ifname);
	const char *settings_str = (*env)->GetStringUTFChars(env, settings, 0);
	size_t settings_len = (*env)->GetStringUTFLength(env, settings);
	int ret = wgTurnOn((struct go_string){
		.str = ifname_str,
		.n = ifname_len
	}, tun_fd, (struct go_string){
		.str = settings_str,
		.n = settings_len
	});
	(*env)->ReleaseStringUTFChars(env, ifname, ifname_str);
	(*env)->ReleaseStringUTFChars(env, settings, settings_str);
	return ret;
}

JNIEXPORT void JNICALL Java_com_wireguard_android_backend_GoBackend_wgTurnOff(JNIEnv *env, jclass c, jint handle)
{
	wgTurnOff(handle);
}

JNIEXPORT jint JNICALL Java_com_wireguard_android_backend_GoBackend_wgGetSocketV4(JNIEnv *env, jclass c, jint handle)
{
	return wgGetSocketV4(handle);
}

JNIEXPORT jint JNICALL Java_com_wireguard_android_backend_GoBackend_wgGetSocketV6(JNIEnv *env, jclass c, jint handle)
{
	return wgGetSocketV6(handle);
}

JNIEXPORT jstring JNICALL Java_com_wireguard_android_backend_GoBackend_wgGetConfig(JNIEnv *env, jclass c, jint handle)
{
	jstring ret;
	char *config = wgGetConfig(handle);
	if (!config)
		return NULL;
	ret = (*env)->NewStringUTF(env, config);
	free(config);
	return ret;
}

JNIEXPORT jstring JNICALL Java_com_wireguard_android_backend_GoBackend_wgVersion(JNIEnv *env, jclass c)
{
	jstring ret;
	char *version = wgVersion();
	if (!version)
		return NULL;
	ret = (*env)->NewStringUTF(env, version);
	free(version);
	return ret;
}

static JavaVM *vm;
static jclass firewall;
static jmethodID allow_method;
extern void wgSetFirewall(int on);

JNIEXPORT void JNICALL Java_com_wireguard_android_backend_Firewall_nativeSet(JNIEnv *env, jclass c, jboolean on)
{
	if (!firewall) {
		(*env)->GetJavaVM(env, &vm);
		allow_method = (*env)->GetStaticMethodID(env, c, "allow", "(I[BI[BI)Z");
		firewall = (*env)->NewGlobalRef(env, c);
	}
	wgSetFirewall(on);
}

int firewallAllow(int proto, void *src, int len, int sport, void *dst, int dport)
{
	JNIEnv *env;
	int attached = 0, result = 1;
	if (!firewall)
		return 1;
	if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) {
		if ((*vm)->AttachCurrentThread(vm, &env, NULL) != JNI_OK)
			return 1;
		attached = 1;
	}
	jbyteArray s = (*env)->NewByteArray(env, len), d = (*env)->NewByteArray(env, len);
	if (s && d) {
		(*env)->SetByteArrayRegion(env, s, 0, len, src);
		(*env)->SetByteArrayRegion(env, d, 0, len, dst);
		result = (*env)->CallStaticBooleanMethod(env, firewall, allow_method, proto, s, sport, d, dport);
	}
	if ((*env)->ExceptionCheck(env)) {
		(*env)->ExceptionClear(env);
		result = 1;
	}
	(*env)->DeleteLocalRef(env, s);
	(*env)->DeleteLocalRef(env, d);
	if (attached)
		(*vm)->DetachCurrentThread(vm);
	return result;
}
