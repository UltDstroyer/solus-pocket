#include <jni.h>
#include "llama.h"
#include <string>
#include <vector>
#include <memory>
#include <mutex>
#include <stdexcept>

static std::mutex guard;
static void quiet(ggml_log_level,const char*,void*) {}
static jbyteArray bytes(JNIEnv* e,const std::string& s){
    auto a=e->NewByteArray(s.size()); if(a)e->SetByteArrayRegion(a,0,s.size(),reinterpret_cast<const jbyte*>(s.data()));return a;
}
static std::string str(JNIEnv* e,jstring x){
    const char* p=e->GetStringUTFChars(x,nullptr); if(!p)throw std::runtime_error("Invalid string");std::string s(p);e->ReleaseStringUTFChars(x,p);return s;
}
extern "C" JNIEXPORT jbyteArray JNICALL Java_me_solus_pocket_NativeAI_askNative(JNIEnv* e,jclass,jstring jmodel,jbyteArray jp) {
    std::lock_guard<std::mutex> lock(guard);
    try {
        static bool initialized=false;
        if(!initialized){llama_log_set(quiet,nullptr);llama_backend_init();initialized=true;}
        std::string path=str(e,jmodel), prompt(e->GetArrayLength(jp),'\0');
        e->GetByteArrayRegion(jp,0,prompt.size(),reinterpret_cast<jbyte*>(prompt.data()));
        auto mp=llama_model_default_params();mp.n_gpu_layers=0;mp.use_mmap=true;
        std::unique_ptr<llama_model,decltype(&llama_model_free)> model(llama_model_load_from_file(path.c_str(),mp),llama_model_free);
        if(!model)throw std::runtime_error("Unable to load GGUF model. Select a compatible Qwen3 model.");
        auto cp=llama_context_default_params();cp.n_ctx=4096;cp.n_batch=4096;cp.n_ubatch=256;cp.n_threads=4;cp.n_threads_batch=4;
        std::unique_ptr<llama_context,decltype(&llama_free)> ctx(llama_init_from_model(model.get(),cp),llama_free);
        if(!ctx)throw std::runtime_error("Not enough memory for the language model");
        const auto* vocab=llama_model_get_vocab(model.get());
        int n=llama_tokenize(vocab,prompt.data(),prompt.size(),nullptr,0,true,true);
        if(n>=0)throw std::runtime_error("Invalid prompt");
        if(-n>3600)throw std::runtime_error("Selected notes exceed the model context. Try a narrower question.");
        std::vector<llama_token> tokens(-n);
        n=llama_tokenize(vocab,prompt.data(),prompt.size(),tokens.data(),tokens.size(),true,true);
        if(n<=0)throw std::runtime_error("Tokenization failed");
        if(llama_decode(ctx.get(),llama_batch_get_one(tokens.data(),n))!=0)throw std::runtime_error("Prompt evaluation failed");
        auto sp=llama_sampler_chain_default_params();
        std::unique_ptr<llama_sampler,decltype(&llama_sampler_free)> sample(llama_sampler_chain_init(sp),llama_sampler_free);
        llama_sampler_chain_add(sample.get(),llama_sampler_init_top_k(20));
        llama_sampler_chain_add(sample.get(),llama_sampler_init_top_p(0.8f,1));
        llama_sampler_chain_add(sample.get(),llama_sampler_init_temp(0.7f));
        llama_sampler_chain_add(sample.get(),llama_sampler_init_dist(42));
        std::string out;
        for(int i=0;i<360;i++){
            llama_token t=llama_sampler_sample(sample.get(),ctx.get(),-1);
            if(llama_vocab_is_eog(vocab,t))break;
            char buf[256];int k=llama_token_to_piece(vocab,t,buf,sizeof(buf),0,false);
            if(k>0)out.append(buf,k);
            if(llama_decode(ctx.get(),llama_batch_get_one(&t,1))!=0)break;
        }
        return bytes(e,out);
    }catch(const std::exception& x){e->ThrowNew(e->FindClass("java/lang/IllegalStateException"),x.what());return nullptr;}
}
