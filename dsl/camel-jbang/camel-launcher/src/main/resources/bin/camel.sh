#!/bin/sh
#
# Licensed to the Apache Software Foundation (ASF) under one or more
# contributor license agreements.  See the NOTICE file distributed with
# this work for additional information regarding copyright ownership.
# The ASF licenses this file to You under the Apache License, Version 2.0
# (the "License"); you may not use this file except in compliance with
# the License.  You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

# resolve links - $0 may be a softlink
PRG="$0"

while [ -h "$PRG" ]; do
  ls=`ls -ld "$PRG"`
  link=`expr "$ls" : '.*-> \(.*\)$'`
  if expr "$link" : '/.*' > /dev/null; then
    PRG="$link"
  else
    PRG=`dirname "$PRG"`/"$link"
  fi
done

PRGDIR=`dirname "$PRG"`
BASEDIR=`cd "$PRGDIR" >/dev/null; pwd`

# Reset the REPO variable. If you need to influence this use the environment setup file.
REPO=

# OS specific support.  $var _must_ be set to either true or false.
cygwin=false;
case "`uname`" in
  CYGWIN*) cygwin=true ;;
esac

# For Cygwin, ensure JAVA_HOME is in UNIX format before it is probed.
if $cygwin ; then
  [ -n "$JAVA_HOME" ] && JAVA_HOME=`cygpath --unix "$JAVA_HOME"`
  [ -n "$CLASSPATH" ] && CLASSPATH=`cygpath --path --unix "$CLASSPATH"`
fi

# --- Shared Java 21+ discovery contract ---
# Candidates are tried in order: JAVACMD, $JAVA_HOME/bin/java, java on PATH, CAMEL_FALLBACK_JAVA.
# ($JAVA_HOME is also how SDKMAN's java candidate exposes its runtime.)
# Each must exist, be executable, and report a Java major version >= CAMEL_MIN_JAVA.
# Probe output is captured and never printed during a normal invocation.
CAMEL_MIN_JAVA=21

# Echo the Java major version of the launcher in $1, or nothing if it cannot be determined.
# The release file of the JDK (bin/../release) has the version, which saves starting a JVM for -version.
camel_java_major() {
  _cjm_ver=
  _cjm_release=`dirname "$1"`/../release
  if [ -f "$_cjm_release" ]; then
    _cjm_ver=`sed -n 's/^JAVA_VERSION="\([0-9][0-9.]*\).*/\1/p' "$_cjm_release" | head -n 1`
  fi
  if [ -z "$_cjm_ver" ]; then
    _cjm_out=`"$1" -version </dev/null 2>&1` || return 1
    _cjm_ver=`echo "$_cjm_out" | sed -n 's/.*version "\([0-9][0-9.]*\).*/\1/p' | head -n 1`
  fi
  [ -n "$_cjm_ver" ] || return 1
  case "$_cjm_ver" in
    1.*) echo "$_cjm_ver" | cut -d. -f2 ;;
    *)   echo "$_cjm_ver" | cut -d. -f1 ;;
  esac
}

# Return 0 and set JAVACMD when $1 is an existing, executable, Java >= CAMEL_MIN_JAVA launcher.
camel_try_java() {
  [ -n "$1" ] || return 1
  [ -x "$1" ] || return 1
  _ctj_major=`camel_java_major "$1"` || return 1
  [ -n "$_ctj_major" ] || return 1
  { [ "$_ctj_major" -ge "$CAMEL_MIN_JAVA" ]; } 2>/dev/null || return 1
  JAVACMD="$1"
  return 0
}

if camel_try_java "$JAVACMD"; then
  :
elif [ -n "$JAVA_HOME" ] && camel_try_java "$JAVA_HOME/bin/java"; then
  :
elif _camel_path_java=`command -v java 2>/dev/null` && camel_try_java "$_camel_path_java"; then
  :
elif camel_try_java "$CAMEL_FALLBACK_JAVA"; then
  :
else
  echo "Error: no suitable Java runtime found. Camel CLI requires Java $CAMEL_MIN_JAVA or newer." 1>&2
  echo "Checked the following sources (in order):" 1>&2
  echo "  1. JAVACMD             = ${JAVACMD:-<unset>}" 1>&2
  echo "  2. JAVA_HOME/bin/java  = ${JAVA_HOME:+$JAVA_HOME/bin/java}" 1>&2
  echo "  3. java on PATH        = ${_camel_path_java:-<not found>}" 1>&2
  echo "  4. CAMEL_FALLBACK_JAVA = ${CAMEL_FALLBACK_JAVA:-<unset>}" 1>&2
  echo "Install a Java $CAMEL_MIN_JAVA+ runtime and either add it to PATH, set JAVA_HOME, or set JAVACMD." 1>&2
  exit 1
fi

if [ -z "$REPO" ]
then
  REPO="$BASEDIR"
fi

# Find the launcher JAR in lib/ beside bin/, excluding sources and javadoc. Its manifest has the class path (the other
# JARs in lib/).
LIBDIR=`cd "$BASEDIR/../lib" 2>/dev/null && pwd`
LAUNCHER_JAR=
for f in "$LIBDIR"/camel-launcher-*.jar; do
  case "$f" in *-sources.jar|*-javadoc.jar) continue ;; esac
  if [ -f "$f" ]; then
    LAUNCHER_JAR="$f"
    break
  fi
done

# Class data sharing: the JVM keeps the classes that a command loads in an archive (one per command, Camel version
# and install directory, in the cache directory of the user), which it creates when the command runs the first time,
# or again when the JDK changed, so the command starts faster from then on. CAMEL_CDS=false turns it off, and so
# do CDS or AOT options of JAVA_OPTS. A JVM without CDS (OpenJ9) ignores the options.
CDS_FILE=
camel_cds_file() {
  [ "$CAMEL_CDS" != "false" ] && [ -n "$LAUNCHER_JAR" ] || return 1
  case "$JAVA_OPTS" in *Xshare*|*SharedArchiveFile*|*AOTCache*|*AOTMode*) return 1 ;; esac
  _cds_cmd=camel
  case "$1" in
    [a-z]*) case "$1" in *[!a-z0-9-]*) ;; *) _cds_cmd="$1" ;; esac ;;
  esac
  _cds_version=`basename "$LAUNCHER_JAR" .jar`
  _cds_version=${_cds_version#camel-launcher-}
  # Include a hash of the install directory so two installs of the same version get separate archives.
  # Different install methods (SDKMAN, Homebrew, zip) place the launcher in different directories;
  # a shared archive from another install points at the wrong JAR (child processes) or returns wrong
  # install-method metadata (camel self-update, update notice).
  _cds_install_hash=`printf '%s' "$BASEDIR" | cksum | cut -d' ' -f1`
  _cds_cache=${XDG_CACHE_HOME:-${HOME:+$HOME/.cache}}
  [ -n "$_cds_cache" ] || return 1
  _cds_dir="$_cds_cache/camel-cli/cds/$_cds_version/$_cds_install_hash"
  # the JVM does not start when the directory of the archive is missing
  mkdir -p "$_cds_dir" 2>/dev/null && [ -w "$_cds_dir" ] || return 1
  CDS_FILE="$_cds_dir/$_cds_cmd.jsa"
  # the JVM does not replace an empty archive (one it stopped writing)
  if [ -f "$CDS_FILE" ] && [ ! -s "$CDS_FILE" ]; then
    rm -f "$CDS_FILE"
  fi
}
camel_cds_file "$1" || CDS_FILE=

# The short commands, which read or send a little and end, run with the C1 compiler only: they end before the C2
# compiler pays off, and start faster with half the CPU. The other commands (run, dev, the TUI, the shell, the MCP
# server, export...) keep C2, and an integration a command starts does not inherit the option. JIT options of
# JAVA_OPTS (such as -XX:TieredStopAtLevel=4) turn it off. A JVM without the option (OpenJ9) ignores it.
JIT_OPTS=
case "$1" in
  ps|get|doc|log|cmd|version|validate|stop|catalog)
    case "$JAVA_OPTS" in
      *TieredStopAtLevel*|*TieredCompilation*|*-Xint*|*-Xcomp*) ;;
      *) JIT_OPTS="-XX:TieredStopAtLevel=1" ;;
    esac
    ;;
esac

# For Cygwin, switch paths to Windows format before running java
if $cygwin; then
  [ -n "$LAUNCHER_JAR" ] && LAUNCHER_JAR=`cygpath --path --windows "$LAUNCHER_JAR"`
  [ -n "$CDS_FILE" ] && CDS_FILE=`cygpath --path --windows "$CDS_FILE"`
  [ -n "$JAVA_HOME" ] && JAVA_HOME=`cygpath --path --windows "$JAVA_HOME"`
  [ -n "$HOME" ] && HOME=`cygpath --path --windows "$HOME"`
  [ -n "$BASEDIR" ] && BASEDIR=`cygpath --path --windows "$BASEDIR"`
  [ -n "$REPO" ] && REPO=`cygpath --path --windows "$REPO"`
fi

# Set JVM options if specified
if [ -z "$JAVA_OPTS" ]; then
  JAVA_OPTS="-Xmx512m"
fi

exec "$JAVACMD" $JAVA_OPTS $JIT_OPTS ${CDS_FILE:+-XX:+AutoCreateSharedArchive} ${CDS_FILE:+"-XX:SharedArchiveFile=$CDS_FILE"} \
  ${CDS_FILE:+"-Xlog:cds*=off"} -jar "$LAUNCHER_JAR" "$@"
