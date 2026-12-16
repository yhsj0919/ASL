#include <sndfile.h>
#include <stdio.h>
#include <string.h>
int main(void) {
 SF_INFO info = {.samplerate=48000,.channels=2,.format=SF_FORMAT_WAV|SF_FORMAT_PCM_16};
 short a[960],b[960];
 for (int i=0;i<960;i++) a[i]=i*61-30000;
 SNDFILE *f=sf_open("verify.wav",SFM_WRITE,&info);
 if(!f || sf_writef_short(f,a,480)!=480 || sf_close(f))return 1;
 info=(SF_INFO){0};
 f=sf_open("verify.wav",SFM_READ,&info);
 if(!f || info.channels!=2 || info.samplerate!=48000 || info.frames!=480 || sf_readf_short(f,b,480)!=480 || sf_close(f) || memcmp(a,b,sizeof(a)))return 2;
 puts(sf_version_string());
 return remove("verify.wav");
}
