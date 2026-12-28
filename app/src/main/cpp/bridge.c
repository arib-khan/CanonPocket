/* SPDX-License-Identifier: GPL-3.0-or-later */
#include <jni.h>
#include <stdlib.h>
#include "upstream/hiscoa-compress.h"
JNIEXPORT jbyteArray JNICALL Java_dev_arib_canonpocket_driver_NativeCodec_compressNative(JNIEnv *env, jobject thiz, jbyteArray input, jint stride, jint lines) {
    (void)thiz;
    if (!input || stride < 8 || stride > 2048 || lines < 1 || lines > 160 || (*env)->GetArrayLength(env,input) != stride*lines) return NULL;
    size_t n = (size_t)stride*lines, cap = n*2+16;
    uint8_t *out = calloc(cap, 1);
    if (!out) return NULL;
    jbyte *in = (*env)->GetByteArrayElements(env,input,NULL);
    if (!in) { free(out); return NULL; }
    size_t len = hiscoa_compress_band(out,cap,in,stride,lines,HISCOA_EOB_NORMAL,&hiscoa_default_params);
    (*env)->ReleaseByteArrayElements(env,input,in,JNI_ABORT);
    jbyteArray result = NULL;
    if (len > 0 && len < cap) {
        result = (*env)->NewByteArray(env,(jsize)len);
        if(result) (*env)->SetByteArrayRegion(env,result,0,(jsize)len,(jbyte*)out);
    }
    free(out); return result;
}
