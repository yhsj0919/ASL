// Run from a video-enabled ASL session against the candidate VA shared library.
#include <stdio.h>
#include <va/va_backend.h>
#define INIT_(a,b) __vaDriverInit_##a##_##b
#define INIT(a,b) INIT_(a,b)
extern VAStatus INIT(VA_MAJOR_VERSION,VA_MINOR_VERSION)(VADriverContextP);
#define EXPECT(expr, expected) do { VAStatus rc=(expr); if (rc!=(expected)) { \
    fprintf(stderr,"%d: %s returned %d, wanted %d\n",__LINE__,#expr,rc,expected); return 1; } } while (0)
#define OK(expr) EXPECT(expr,VA_STATUS_SUCCESS)

int main(void) {
    struct VADriverVTable v={0};
    struct VADriverContext ctx={.vtable=&v};
    VAConfigID enc,dec;
    VAContextID first,second,writer;
    VASurfaceID surface;
    OK(INIT(VA_MAJOR_VERSION,VA_MINOR_VERSION)(&ctx));
    OK(v.vaCreateConfig(&ctx,VAProfileH264High,VAEntrypointEncSlice,NULL,0,&enc));
    OK(v.vaCreateConfig(&ctx,VAProfileH264High,VAEntrypointVLD,NULL,0,&dec));
    OK(v.vaCreateSurfaces2(&ctx,VA_RT_FORMAT_YUV420,640,480,&surface,1,NULL,0));
    OK(v.vaCreateContext(&ctx,enc,640,480,0,NULL,0,&first));
    OK(v.vaCreateContext(&ctx,enc,640,480,0,NULL,0,&second));
    OK(v.vaCreateContext(&ctx,dec,640,480,0,NULL,0,&writer));
    OK(v.vaBeginPicture(&ctx,first,surface));
    OK(v.vaBeginPicture(&ctx,second,surface));
    EXPECT(v.vaDestroySurfaces(&ctx,&surface,1),VA_STATUS_ERROR_SURFACE_BUSY);
    EXPECT(v.vaBeginPicture(&ctx,writer,surface),VA_STATUS_ERROR_SURFACE_BUSY);
    // A failed end releases just this reader. Aborting the other must release the last one.
    EXPECT(v.vaEndPicture(&ctx,first),VA_STATUS_ERROR_INVALID_BUFFER);
    EXPECT(v.vaDestroySurfaces(&ctx,&surface,1),VA_STATUS_ERROR_SURFACE_BUSY);
    OK(v.vaDestroyContext(&ctx,second));
    OK(v.vaBeginPicture(&ctx,writer,surface));
    EXPECT(v.vaBeginPicture(&ctx,first,surface),VA_STATUS_ERROR_SURFACE_BUSY);
    OK(v.vaDestroyContext(&ctx,writer));
    OK(v.vaDestroySurfaces(&ctx,&surface,1));
    OK(v.vaDestroyContext(&ctx,first));
    OK(v.vaTerminate(&ctx));
    puts("PASS: shared readers, exclusive writer, error and abort cleanup");
    return 0;
}
