#include <jni.h>
#include "whisper.h"
#include <fstream>
#include <memory>
#include <vector>
#include <stdexcept>
#include <mutex>
#include <string>
#include <cstdint>
static std::mutex guard;
static void quiet(ggml_log_level,const char*,void*) {}
static std::string str(JNIEnv* e,jstring x){const char* p=e->GetStringUTFChars(x,nullptr);if(!p)throw std::runtime_error("Invalid path");std::string s(p);e->ReleaseStringUTFChars(x,p);return s;}
static jbyteArray bytes(JNIEnv* e,const std::string& s){auto a=e->NewByteArray(s.size());if(a)e->SetByteArrayRegion(a,0,s.size(),reinterpret_cast<const jbyte*>(s.data()));return a;}
extern "C" JNIEXPORT jbyteArray JNICALL Java_me_solus_pocket_NativeAI_transcribeNative(JNIEnv* e,jclass,jstring model,jstring wav){
    std::lock_guard<std::mutex> lock(guard);
    try{
        whisper_log_set(quiet,nullptr);
        std::ifstream f(str(e,wav),std::ios::binary|std::ios::ate);
        if(!f)throw std::runtime_error("Cannot read recorded audio");
        auto length=f.tellg();if(length<=44||length>static_cast<std::streamoff>(16000*2*60*30+44))throw std::runtime_error("Recording is empty or exceeds 30 minutes");
        f.seekg(44);std::vector<int16_t> raw((static_cast<size_t>(length)-44)/2);f.read(reinterpret_cast<char*>(raw.data()),raw.size()*2);if(!f)throw std::runtime_error("Audio is incomplete");
        std::vector<float> samples; samples.reserve(raw.size());for(int16_t x:raw)samples.push_back(x/32768.f);
        auto cp=whisper_context_default_params();cp.use_gpu=false;
        std::unique_ptr<whisper_context,decltype(&whisper_free)> ctx(whisper_init_from_file_with_params(str(e,model).c_str(),cp),whisper_free);
        if(!ctx)throw std::runtime_error("Cannot load Whisper English model");
        auto p=whisper_full_default_params(WHISPER_SAMPLING_GREEDY);p.language="en";p.n_threads=4;p.translate=false;p.no_context=true;p.print_progress=false;p.print_realtime=false;p.print_timestamps=false;p.print_special=false;
        if(whisper_full(ctx.get(),p,samples.data(),samples.size())!=0)throw std::runtime_error("Transcription failed");
        std::string out;for(int i=0;i<whisper_full_n_segments(ctx.get());i++)out+=whisper_full_get_segment_text(ctx.get(),i);
        return bytes(e,out);
    }catch(const std::exception& x){e->ThrowNew(e->FindClass("java/lang/IllegalStateException"),x.what());return nullptr;}
}
