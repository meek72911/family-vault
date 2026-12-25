#include <stdint.h>
#include <stddef.h>
#include <jni.h>
#include "vaultblood.h"
JNIEXPORT jint JNICALL Java_local_family_vault_BloodIndex_nativeFilter(JNIEnv *env,jclass cls,jbyteArray r,jbyteArray p,jbyteArray o) {
    (void)cls;
    if(!r || !p || !o) return -1;
    jsize rn=(*env)->GetArrayLength(env,r),pn=(*env)->GetArrayLength(env,p),on=(*env)->GetArrayLength(env,o);
    if(rn<0 || rn%106 || on!=rn/106 || on>100000 || (pn!=0&&pn!=43)) return -1;
    if(on==0) return 0;
    jbyte *rb=(*env)->GetByteArrayElements(env,r,NULL),*pb=NULL,*ob=NULL;
    if(!rb) return -1;
    if(pn){pb=(*env)->GetByteArrayElements(env,p,NULL);if(!pb) goto fail;}
    ob=(*env)->GetByteArrayElements(env,o,NULL);
    if(!ob) goto fail;
    int32_t n=vault_filter((const uint8_t*)rb,(size_t)rn,(const uint8_t*)pb,(size_t)pn,(uint8_t*)ob,(size_t)on);
    if(blood_last_trap_code()!=0) n=-1;
    (*env)->ReleaseByteArrayElements(env,o,ob,0);
    if(pb) (*env)->ReleaseByteArrayElements(env,p,pb,JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env,r,rb,JNI_ABORT);
    return (jint)n;
fail:
    if(pb) (*env)->ReleaseByteArrayElements(env,p,pb,JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env,r,rb,JNI_ABORT);
    return -1;
}
