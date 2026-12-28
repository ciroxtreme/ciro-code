set -euo pipefail
R=https://packages.termux.dev/apt/termux-main
curl -fsSL $R/dists/stable/main/binary-aarch64/Packages -o /tmp/Packages
mkdir -p /tmp/deb app/src/main/assets/proot
for p in proot libtalloc libandroid-shmem; do
  read -r file sum < <(awk -v p="$p" 'BEGIN{RS="";FS="\n"} $1=="Package: "p{for(i=1;i<=NF;i++){split($i,a,": ");if(a[1]=="Filename")f=a[2];if(a[1]=="SHA256")s=a[2]}print f,s}' /tmp/Packages)
  curl -fsSL "$R/$file" -o /tmp/$p.deb
  echo "$sum  /tmp/$p.deb" | sha256sum -c
  dpkg-deb -x /tmp/$p.deb /tmp/deb
done
U=/tmp/deb/data/data/com.termux/files/usr
cp -L $U/bin/proot $U/libexec/proot/loader $U/lib/libtalloc.so.2 $U/lib/libandroid-shmem.so app/src/main/assets/proot/
B=https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release
curl -fsSL $B/SHA256SUMS | grep 'base-arm64.tar.gz$' | sort -V -k2 | tail -1 | awk -v b=$B '{sub(/^\*/,"",$2); print $1" "b"/"$2}' > app/src/main/assets/ubuntu.txt
cat app/src/main/assets/ubuntu.txt; test -s app/src/main/assets/ubuntu.txt
