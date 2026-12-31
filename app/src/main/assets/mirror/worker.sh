umask 077
flag=$1
state="$flag.state"
[ -f "$flag" ] && [ -f "$state" ] || exit 1
exec 8<>"$state" || exit 1
dir=$(mktemp -d /data/local/tmp/kpad.XXXXXXXX) || exit 1
cd "$dir" || exit 1
cleanup(){
 stop_draw
 rm -f ./kpad_draw
 rmdir "$dir"
}
msg(){
 if [ "$lastmsg" != "$*" ] || [ "$ticks" -ge 5 ]; then
  echo "$*" > /proc/self/fd/8 || exit 1
  lastmsg="$*"
  ticks=0
 fi
 ticks=$((ticks+1))
}
pause_draw(){ stop_draw; msg "$*"; sleep 2; }
# Request one fresh composition after attaching or detaching the mirror.
refresh(){
 [ "$(getprop ro.build.version.incremental)" = OS4.0.4.0.XAKCNXM ] || return 0
 service call SurfaceFlinger 1005 >/dev/null 2>&1
}
stop_draw(){
 if [ -n "$child" ]; then kill "$child" 2>/dev/null; wait "$child" 2>/dev/null; refresh; fi
 child=; prev=
}
trap cleanup EXIT
trap 'exit' TERM INT
geometry(){
 cmd display get-displays 2>/dev/null | awk '
 /^Display id / {
   w=h="";id=$3; sub(/:$/,"",id)
   for(i=1;i<=NF;i++) if($i=="real"){w=$(i+1);h=$(i+3);sub(/,$/,"",h);break}
   if(id=="0" && /local:4627039422300187648/){a=w;b=h}
   if(/type EXTERNAL,/ && /uniqueId "local:/ && /state ON,/ && /rotation 0,/){d=id;x=w;y=h;n++}
 }
 END{if(n==1 && d>0 && a && b && x && y)print d,a,b,x,y}'
}

cat "$flag" >./kpad_draw || exit 1
echo '99461982facdd715f03e3fe0e93307b452db0a86d87e5e9a68f66c019ea20da6  kpad_draw' | sha256sum -c - >/dev/null || exit 1
chmod 700 ./kpad_draw || exit 1
active(){ [ -f "$flag" ] && [ -f "$state" ]; }
ticks=0
while active; do
 grep -qx connected /sys/class/drm/card0-DP-1/status || { pause_draw 后台运行中，等待连接外屏; continue; }
 g=$(geometry)
 [ -n "$g" ] || { pause_draw 等待单个横向外屏; continue; }
 set -- $g
 stack=$(dumpsys display 2>/dev/null | awk -F= -v id="$1" '/^    mDisplayId=/{hit=($2==id)} hit && /^    mLayerStack=/{s=$2} hit && /^    mHasContent=/{if($2=="false")print s;hit=0}')
 case "$stack" in ''|0|*[!0-9]*) pause_draw 等待系统镜像模式; continue;; esac
 if [ "$prev" != "$stack $g" ]; then
  stop_draw
  active || exit
  ./kpad_draw "$stack" "$2" "$3" "$4" "$5" 8>&- >/dev/null 2>&1 &
  child=$!
  prev="$stack $g"
  sleep 0.3
  refresh
 fi
 kill -0 "$child" 2>/dev/null || { pause_draw 镜像进程已退出，正在重试; continue; }
 msg 正在同步第三方绘制窗口
 sleep 1
done
