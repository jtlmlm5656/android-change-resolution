umask 077
flag=$1
state="$flag.state"
active(){ [ -f "$flag" ] && [ -f "$state" ]; }
connected(){ grep -qx connected /sys/class/drm/card0-DP-1/status; }
active || exit 1
exec 8<>"$state" || exit 1
dir=$(mktemp -d /data/local/tmp/kpad_audio.XXXXXXXX) || exit 1
cd "$dir" || exit 1
route(){ CLASSPATH="$dir/route.dex" app_process /system/bin Route "$1"; }
cleanup(){
 if [ "$changed" = 1 ] && connected; then route restore; fi
 rm -f ./route.dex
 rmdir "$dir"
}
trap cleanup EXIT
trap 'exit' TERM INT
cat "$flag" >route.dex || exit 1
echo '94e6675a7fff03bb9759441fb3d51d40bf9e3654acdc5a020793741b6297d1cf  route.dex' | sha256sum -c - >/dev/null || exit 1
chmod 400 route.dex || exit 1
media(){
 dumpsys audio | awk '/^- STREAM_MUSIC:/{m=1} m && /Devices:/ {if(NF==2)print $2;exit}'
}
msg(){ echo "$*" > /proc/self/fd/8 || exit 1; }
while active; do
 if ! connected; then
  changed=0
  msg 等待连接外屏
 else
  device=$(media)
  if [ "$device" = 'hdmi(400)' ] && active; then
   if route speaker; then changed=1; fi
   sleep 0.5
   device=$(media)
  fi
  case "$device" in
   'speaker(2)') msg 媒体声音由平板扬声器播放;;
   'hdmi(400)') msg 切换未生效，正在重试;;
   *) msg 保留系统当前音频输出;;
  esac
 fi
 for i in 1 2 3 4; do active || exit; sleep 1; done
done
