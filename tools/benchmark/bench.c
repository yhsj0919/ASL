/* Same freestanding ARM64 Linux executable for PRoot and AVF. No libc. */
typedef unsigned long u64;
static long call(long n,long a,long b,long c,long d) {
    register long x8 __asm__("x8")=n;
    register long x0 __asm__("x0")=a, x1 __asm__("x1")=b;
    register long x2 __asm__("x2")=c, x3 __asm__("x3")=d;
    __asm__ volatile("svc 0":"+r"(x0):"r"(x8),"r"(x1),"r"(x2),"r"(x3):"memory");
    return x0;
}
static u64 now(void) { long t[2]; call(113,1,(long)t,0,0); return t[0]*1000000000UL+t[1]; }
static void out(const char *s) { long n=0; while(s[n])n++; call(64,1,(long)s,n,0); }
static void number(u64 n) { char b[24]; int i=24; do {b[--i]='0'+n%10;n/=10;}while(n); call(64,1,(long)(b+i),24-i,0); }
static void result(const char *name,u64 start) { u64 elapsed=now()-start; out(name);out(",");number(elapsed);out("\n"); }
static char buffer[65536];
static volatile u64 checksum;
void entry(long *stack) {
    long argc=stack[0]; char **argv=(char **)(stack+1);
    if(argc>1) { call(93,0,0,0,0); }
    char **env=argv+argc+1;
    out("ALR_BENCH_V1 nanoseconds, single thread, 5 rounds\n");
    for(int round=0;round<5;round++) {
        out("round,");number(round+1);out("\n");
        u64 t=now(), x=123456789;
        for(u64 i=0;i<100000000;i++) {x^=x<<13; x^=x>>7; x^=x<<17;}
        checksum=x; result("cpu_xorshift_100m",t);
        t=now(); for(int i=0;i<100000;i++)call(172,0,0,0,0);
        result("getpid_100k",t);
        t=now();
        for(int i=0;i<10000;i++) {long fd=call(56,-100,(long)"/proc/version",0,0); if(fd<0){out("ERROR open\n");call(93,1,0,0,0);}call(57,fd,0,0,0);}
        result("open_close_10k",t);
        long fd=call(56,-100,(long)"/tmp/alr-bench-v1.data",577,0600);
        if(fd<0){out("ERROR create\n");call(93,1,0,0,0);}
        for(int i=0;i<65536;i++)buffer[i]=(char)(i*31+round);
        t=now();
        for(int i=0;i<1024;i++)if(call(64,fd,(long)buffer,65536,0)!=65536){out("ERROR write\n");call(93,1,0,0,0);}
        if(call(82,fd,0,0,0)<0){out("ERROR fsync\n");call(93,1,0,0,0);}
        result("write_fsync_64m",t);call(57,fd,0,0,0);
        fd=call(56,-100,(long)"/tmp/alr-bench-v1.data",0,0);t=now();
        for(int i=0;i<1024;i++)if(call(63,fd,(long)buffer,65536,0)!=65536){out("ERROR read\n");call(93,1,0,0,0);}
        result("cached_read_64m",t);call(57,fd,0,0,0);
        call(35,-100,(long)"/tmp/alr-bench-v1.data",0,0);
        t=now();
        for(int i=0;i<200;i++) {
            long pid=call(220,17,0,0,0);
            if(pid==0){char *args[]={argv[0],"child",0};call(221,(long)argv[0],(long)args,(long)env,0);call(93,2,0,0,0);}
            int status=0;
            if(pid<0||call(260,pid,(long)&status,0,0)<0||status){out("ERROR exec\n");call(93,1,0,0,0);}
        }
        result("fork_exec_200",t);
    }
    out("ALR_BENCH_DONE\n");call(93,0,0,0,0);
}
