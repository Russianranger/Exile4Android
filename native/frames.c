#include <android/hardware_buffer_jni.h>
#include <jni.h>
#include <stdint.h>
#include <string.h>

/* Each frame owns a fresh buffer until Android releases the wrapped bitmap. */
JNIEXPORT jobject JNICALL
Java_io_github_russianranger_exile4android_FramePanel_upload(JNIEnv *env, jclass unused,
                                                             jobject pixels) {
    (void)unused;
    uint8_t *src=(*env)->GetDirectBufferAddress(env,pixels);
    if(!src || (*env)->GetDirectBufferCapacity(env,pixels)<320*180*4)return NULL;
    AHardwareBuffer_Desc d={.width=320,.height=180,.layers=1,
        .format=AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM,
        .usage=AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE|AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN};
    AHardwareBuffer *b=NULL;
    if(AHardwareBuffer_allocate(&d,&b)!=0)return NULL;
    AHardwareBuffer_describe(b,&d);
    uint8_t *raw=NULL;
    jobject result=NULL;
    if(!AHardwareBuffer_lock(b,AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN,-1,NULL,(void**)&raw)) {
        for(unsigned y=0;y<180;y++){
            uint8_t *dst=raw+y*d.stride*4;
            for(unsigned x=0;x<320;x++,src+=4,dst+=4) {
                dst[0]=src[2];dst[1]=src[1];dst[2]=src[0];dst[3]=255;
            }
        }
        if(!AHardwareBuffer_unlock(b,NULL)) result=AHardwareBuffer_toHardwareBuffer(env,b);
    }
    AHardwareBuffer_release(b);
    return result;
}
