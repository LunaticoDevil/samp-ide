#!/bin/bash

set -eu

Color_Off='\033[0m'
Red='\033[0;31m'
Green='\033[0;32m'
Blue='\033[0;34m'
Orange="\e[38;5;208m"

yes='^[Yy][Ee]?[Ss]?$'

# Defualt values
arch=$(uname -m)
install_dir=$HOME
sdkver_org=34.0.4
with_cmdline=true
assume_yes=false
manifest="https://raw.githubusercontent.com/AndroidIDEOfficial/androidide-tools/main/manifest.json"
pkgm="pkg"
pkg_curl="libcurl"
pkgs="jq tar"
jdk_version="17"

print_info() {
  # shellcheck disable=SC2059
  printf "${Blue}$1$Color_Off\n"
}

print_err() {
  # shellcheck disable=SC2059
  printf "${Red}$1$Color_Off\n"
}

print_warn() {
  # shellcheck disable=SC2059
  printf "${Orange}$1$Color_Off\n"
}

print_success() {
  # shellcheck disable=SC2059
  printf "${Green}$1$Color_Off\n"
}

is_yes() {

  msg=$1

  printf "%s ([y]es/[n]o): " "$msg"

  if [ "$assume_yes" == "true" ]; then
    ans="y"
    echo $ans
  else
    read -r ans
  fi

  if [[ "$ans" =~ $yes ]]; then
    return 0
  fi

  return 1
}

check_arg_value() {
  option_name="$1"
  arg_value="$2"
  if [[ -z "$arg_value" ]]; then
    print_err "No value provided for $option_name!" >&2
    exit 1
  fi
}

check_command_exists() {
  if command -v "$1" &>/dev/null; then
    return
  else
    print_err "Command '$1' not found!"
    exit 1
  fi
}

# shellcheck disable=SC2068
install_packages() {
  if [ "$assume_yes" == "true" ]; then
    $pkgm install $@ -y
  else
    $pkgm install $@
  fi
}

# Whether apt can actually reach and verify the repository.
# The signing key shipped in the bootstrap expired on 2025-02-18; AptKeyring (in the app)
# replaces it with the owner's renewed key on startup. This checks whether that worked,
# instead of assuming it did and dying halfway through the install.
apt_repo_usable=unknown

check_apt() {
  if [ "$apt_repo_usable" != "unknown" ]; then
    return 0
  fi

  # Which signing key is actually on disk. 'e7c8b536' is the renewed key that AptKeyring
  # installs; 'f2135112' is the expired one from the bootstrap. Printed because the app
  # installs the key silently, and without this there is no way to tell which one is in use.
  keyfile="$SYSROOT/share/termux-keyring/itsaky.gpg"
  if [ -f "$keyfile" ]; then
    keyhash=$(sha256sum "$keyfile" | cut -c1-8)
    case "$keyhash" in
      e7c8b536) print_success "APT signing key: renewed ($keyhash)" ;;
      f2135112) print_warn "APT signing key: EXPIRED ($keyhash) — the app did not replace it" ;;
      *) print_warn "APT signing key: unrecognized ($keyhash)" ;;
    esac
  else
    print_warn "APT signing key not found at $keyfile"
  fi

  print_info "Checking the package repository..."
  apt_output=$(apt-get update 2>&1) || true

  if echo "$apt_output" | grep -qiE "EXPKEYSIG|NO_PUBKEY|is not signed"; then
    apt_repo_usable=false
    print_warn "The repository signature could not be verified:"
    echo "$apt_output" | grep -iE "EXPKEYSIG|NO_PUBKEY|is not signed" | head -2
    print_warn "Falling back to installing packages directly from the repository."
  elif echo "$apt_output" | grep -qiE "^Err:|Could not connect|Temporary failure"; then
    apt_repo_usable=false
    print_warn "The repository could not be reached. Falling back to direct downloads."
  else
    apt_repo_usable=true
    print_success "Package repository is usable."
  fi

  echo ""
}

# Fallback that installs a package without apt, from the SAME repository over HTTPS.
#
# It reads the repository's own package index, takes the SHA-256 that the index publishes for
# the package, downloads the .deb and refuses to install it unless the checksum matches. So
# origin and integrity are still verified; what is lost, relative to apt, is the maintainer's
# signature over the index itself.
install_from_deb() {
  repo="https://packages.androidide.com/apt/termux-main"
  index="$TMPDIR/idesetup-Packages"

  if [ ! -s "$index" ]; then
    print_info "Downloading the package index..."
    curl -fsSL -o "$index" "$repo/dists/stable/main/binary-${arch}/Packages" || {
      print_err "Could not download the package index."
      return 1
    }
  fi

  debs=""
  for pkg in "$@"; do
    entry=$(awk -v p="$pkg" '
      $1 == "Package:" { inpkg = ($2 == p) }
      inpkg && $1 == "Filename:" { fn = $2 }
      inpkg && $1 == "SHA256:" { sum = $2 }
      inpkg && fn != "" && sum != "" { print fn " " sum; exit }
    ' "$index")

    if [ -z "$entry" ]; then
      print_err "Package '$pkg' was not found in the repository index."
      return 1
    fi

    filename=${entry%% *}
    checksum=${entry##* }
    deb="$TMPDIR/$(basename "$filename")"

    print_info "Downloading $pkg..."
    curl -fsSL -o "$deb" "$repo/$filename" || {
      print_err "Could not download $pkg."
      return 1
    }

    actual=$(sha256sum "$deb" | cut -d' ' -f1)
    if [ "$actual" != "$checksum" ]; then
      print_err "Checksum mismatch for $pkg. Refusing to install it."
      rm -f "$deb"
      return 1
    fi

    debs="$debs $deb"
  done

  # shellcheck disable=SC2086
  dpkg -i $debs || return 1
  # shellcheck disable=SC2086
  rm -f $debs
  return 0
}

# Installs packages through apt, or through the fallback when apt cannot verify the repo.
install_packages_resilient() {
  check_apt

  if [ "$apt_repo_usable" = "true" ]; then
    install_packages "$@" && return 0
    print_warn "apt could not install: $*. Trying a direct download."
  fi

  install_from_deb "$@"
}

print_help() {
  echo "AndroidIDE build tools installer"
  echo "This script helps you easily install build tools in AndroidIDE."
  echo ""
  echo "Usage:"
  echo "${0} -s 34.0.4 -c -j 17"
  echo "This will install Android SDK 34.0.4 with command line tools and JDK 17."
  echo ""
  echo "Options :"
  echo "-i   Set the installation directory. Defaults to \$HOME."
  echo "-s   Android SDK version to download."
  echo "-c   Download Android SDK with command line tools."
  echo "-m   Manifest file URL. Defaults to 'manifest.json' in 'androidide-tools' GitHub repository."
  echo "-j   OpenJDK version to install. Values can be '17' or '21'"
  echo "-g   Install package: 'git'."
  echo "-o   Install package: 'git'."
  echo "-y   Assume \"yes\" as answer to all prompts and run non-interactively."
  echo ""
  echo "For testing purposes:"
  echo "-a   CPU architecture. Extracted using 'uname -m' by default."
  echo "-p   Package manager. Defaults to 'pkg'."
  echo "-l   Name of curl package that will be installed before starting installation process. Defaults to 'libcurl'."
  echo ""
  echo "-h   Prints this message."
}

download_and_extract() {
  # Display name to use in print messages
  name=$1

  # URL to download from
  url=$2

  # Directory in which the downloaded archive will be extracted
  dir=$3

  # Destination path for downloading the file
  dest=$4

  if [ ! -d "$dir" ]; then
    mkdir -p "$dir"
  fi

  cd "$dir"

  do_download=true
  if [ -f "$dest" ]; then
    name=$(basename "$dest")
    print_info "File ${name} already exists."
    if is_yes "Do you want to skip the download process?"; then
      do_download=false
    fi
    echo ""
  fi

  if [ "$do_download" = "true" ]; then
    print_info "Downloading $name..."
    curl -L -o "$dest" "$url" --http1.1
    print_success "$name has been downloaded."
    echo ""
  fi

  if [ ! -f "$dest" ]; then
    print_err "The downloaded file $name does not exist. Cannot proceed..."
    exit 1
  fi

  # Extract the downloaded archive
  print_info "Extracting downloaded archive..."
  tar xvJf "$dest" && print_info "Extracted successfully"

  echo ""

  # Delete the downloaded file
  rm -vf "$dest"

  # cd into the previous working directory
  cd -
}

download_comp() {
  nm=$1
  jq_query=$2
  mdir=$3
  dname=$4
  # regex matching the archive's file name, used when jq is unavailable
  file_pattern=$5

  # Extract the Android SDK URL
  print_info "Extracting URL for $nm from manifest..."

  if command -v jq >/dev/null 2>&1; then
    url=$(jq -r "${jq_query}" "$downloaded_manifest")
  else
    # jq itself comes from the package repository, so it may not be installed when the
    # repository is unreachable. The manifest is a flat list of URLs; matching the archive
    # name is enough to pick the right one.
    print_warn "jq is not installed, reading the manifest with grep instead."
    url=$(grep -o "https://[^\"]*${file_pattern}" "$downloaded_manifest" | head -1)
  fi

  if [ -z "$url" ] || [ "$url" = "null" ]; then
    print_err "Could not find the download URL for $nm in the manifest."
    exit 1
  fi

  print_success "Found URL: $url"
  echo ""

  # Download and extract the Android SDK build tools
  download_and_extract "$nm" "$url" "$mdir" "$mdir/$dname.tar.xz"
}

## NOTE!
## When adding more installation configuration arguments,
# add them in com.itsaky.andridide.models.IdeSetupArgument as well
while [ $# -gt 0 ]; do
  case $1 in
  -c | --with-cmdline-tools)
    shift
    with_cmdline=false
    ;;
  -g | --with-git)
    shift
    pkgs+=" git"
    ;;
  -o | --with-openssh)
    shift
    pkgs+=" openssh"
    ;;
  -y | --assume-yes)
    shift
    assume_yes=true
    ;;
  -i | --install-dir)
    shift
    check_arg_value "--install-dir" "${1:-}"
    install_dir="$1"
    ;;
  -m | --manifest)
    shift
    check_arg_value "--manifest" "${1:-}"
    manifest="$1"
    ;;
  -s | --sdk)
    shift
    check_arg_value "--sdk" "${1:-}"
    sdkver_org="$1"
    ;;
  -j | --jdk)
    shift
    check_arg_value "--jdk" "${1:-}"
    jdk_version="$1"
    ;;
  -a | --arch)
    shift
    check_arg_value "--arch" "${1:-}"
    arch="$1"
    ;;
  -p | --package-manager)
    shift
    check_arg_value "--package-manager" "${1:-}"
    pkgm="$1"
    ;;
  -l | --curl)
    shift
    check_arg_value "--curl" "${1:-}"
    pkg_curl="$1"
    ;;
  -h | --help)
    print_help
    exit 0
    ;;
  -*)
    echo "Invalid option: $1" >&2
    exit 1
    ;;
  *) break ;;
  esac
  shift
done

if [ "$arch" = "armv7l" ]; then
  arch="arm"
fi

# 64-bit CPU in 32-bit mode
if [ "$arch" = "armv8l" ]; then
  arch="arm"
fi

check_command_exists "$pkgm"

if [ "$jdk_version" == "21" ]; then
  print_warn "OpenJDK 21 support in AndroidIDE is experimental. It may or may not work properly."
  print_warn "Also, OpenJDK 21 is only supported in Gradle v8.4 and newer. Older versions of Gradle will NOT work!"
  if ! is_yes "Do you still want to install OpenJDK 21?"; then
    jdk_version="17"
    print_info "OpenJDK version has been reset to '17'"
  fi
fi

if [ "$jdk_version" != "17" ] && [ "$jdk_version" != "21" ]; then
  print_err "Invalid JDK version '$jdk_version'. Value can be '17' or '21'."
  exit 1
fi

sdk_version="_${sdkver_org//'.'/'_'}"

pkgs+=" $pkg_curl"

echo "------------------------------------------"
echo "Installation directory    : ${install_dir}"
echo "SDK version               : ${sdkver_org}"
echo "JDK version               : ${jdk_version}"
echo "With command line tools   : ${with_cmdline}"
echo "Extra packages            : ${pkgs}"
echo "CPU architecture          : ${arch}"
echo "------------------------------------------"

if ! is_yes "Confirm configuration"; then
  print_err "Aborting..."
  exit 1
fi

if [ ! -f "$install_dir" ]; then
  print_info "Installation directory does not exist. Creating directory..."
  mkdir -p "$install_dir"
fi

if [ ! command -v "$pkgm" ] &>/dev/null; then
  print_err "'$pkgm' command not found. Try installing 'termux-tools' and 'apt'."
  exit 1
fi

# Update repositories and packages
print_info "Update packages..."

# 'set -eu' is on, and both of these routinely exit non-zero for partial or transient
# failures. Letting that abort the setup leaves the user stuck on the onboarding screen
# forever, since nothing gets installed. Failures that actually matter surface below, where
# install_packages is still fatal.
$pkgm update || print_warn "Could not refresh the package lists. Continuing anyway..."
if [ "$assume_yes" == "true" ]; then
  $pkgm upgrade -y || print_warn "Could not upgrade packages. Continuing anyway..."
else
  $pkgm upgrade || print_warn "Could not upgrade packages. Continuing anyway..."
fi

# Install required packages
print_info "Installing required packages.."
# shellcheck disable=SC2086
if install_packages_resilient $pkgs; then
  print_success "Packages installed"
else
  # Not fatal: the only one this script truly needs is curl, and it ships with the bootstrap.
  # jq is used to read the manifest, and there is a grep fallback for it below.
  print_warn "Could not install: $pkgs. Continuing — the setup will work around it."
fi
echo ""

# Download the manifest.json file
print_info "Downloading manifest file..."
downloaded_manifest="$install_dir/manifest.json"
curl -L -o "$downloaded_manifest" "$manifest" && print_success "Manifest file downloaded"
echo ""

# Install the Android SDK
download_comp "Android SDK" ".android_sdk" "$install_dir" "android-sdk" "android-sdk\.tar\.xz"

# Install build tools
download_comp "Android SDK Build Tools" ".build_tools | .${arch} | .${sdk_version}" "$install_dir/android-sdk" "android-sdk-build-tools" "build-tools-${sdkver_org}-${arch}\.tar\.xz"

# Install platform tools
download_comp "Android SDK Platform Tools" ".platform_tools | .${arch} | .${sdk_version}" "$install_dir/android-sdk" "android-sdk-platform-tools" "platform-tools-${sdkver_org}-${arch}\.tar\.xz"

if [ "$with_cmdline" = true ]; then
  # Install the Command Line tools
  download_comp "Command-line tools" ".cmdline_tools" "$install_dir/android-sdk" "cmdline-tools" "cmdline-tools\.tar\.xz"
fi

# Install JDK
# The dependencies are listed explicitly because the fallback path uses dpkg, which does not
# resolve them on its own. A missing libjpeg-turbo leaves openjdk unpacked but unconfigured,
# which means no 'java' on PATH and no symlink in $PREFIX/opt — and the IDE then reports that
# no JDK is installed, with no hint as to why.
print_info "Installing package: 'openjdk-$jdk_version'"
if install_packages_resilient zlib libiconv libjpeg-turbo "openjdk-$jdk_version"; then
  print_success "JDK $jdk_version has been installed."
else
  print_err "Could not install the JDK. AndroidIDE will not be able to build projects."
  print_err "Run this script again once the network is back, or install it manually with:"
  print_err "  pkg install openjdk-$jdk_version"
  exit 1
fi

# The IDE only considers the JDK installed if it can actually run it, so verify here rather
# than letting the user find out on the setup screen with no explanation.
if [ -x "$SYSROOT/opt/openjdk-${jdk_version}.0/bin/java" ]; then
  "$SYSROOT/opt/openjdk-${jdk_version}.0/bin/java" -version 2>&1 | head -1
elif [ -x "$SYSROOT/opt/openjdk/bin/java" ]; then
  "$SYSROOT/opt/openjdk/bin/java" -version 2>&1 | head -1
else
  print_err "The JDK was installed but no runnable 'java' was found under $SYSROOT/opt."
  print_err "Contents of $SYSROOT/opt:"
  ls -l "$SYSROOT/opt" || true
  exit 1
fi
echo ""

jdk_dir="$SYSROOT/opt/openjdk"

print_info "Updating ide-environment.properties..."
print_info "JAVA_HOME=$jdk_dir"
echo ""
props_dir="$SYSROOT/etc"
props="$props_dir/ide-environment.properties"

if [ ! -d "$props_dir" ]; then
  mkdir -p "$props_dir"
fi

if [ ! -e "$props" ]; then
  printf "JAVA_HOME=%s" "$jdk_dir" >"$props" && print_success "Properties file updated successfully!"
else
  if is_yes "$props file already exists. Would you like to overwrite it?"; then
    printf "JAVA_HOME=%s" "$jdk_dir" >"$props" && print_success "Properties file updated successfully!"
  else
    print_err "Manually edit $SYSROOT/etc/ide-environment.properties file and set JAVA_HOME and ANDROID_SDK_ROOT."
  fi
fi

rm -vf "$downloaded_manifest"
print_success "Downloads completed. You are ready to go!"