/* SPDX-License-Identifier: GPL-3.0-or-later */
#include <stdio.h>
#include <stdlib.h>
#include "hiscoa-compress.h"
int main(int argc,char **argv){
 if(argc!=3)return 2;
 unsigned stride=atoi(argv[1]),lines=atoi(argv[2]); size_t n=stride*lines,cap=n*2+16;
 if(stride<8||stride>2048||lines<1||lines>160)return 2;
 unsigned char *in=malloc(n),*out=calloc(cap,1);
 if(!in||!out||fread(in,1,n,stdin)!=n)return 3;
 size_t len=hiscoa_compress_band(out,cap,in,stride,lines,HISCOA_EOB_NORMAL,&hiscoa_default_params);
 if(!len||len>=cap)return 4;
 fwrite(out,1,len,stdout);free(in);free(out);return 0;
}
