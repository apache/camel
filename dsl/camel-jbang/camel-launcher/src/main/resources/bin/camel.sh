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
# The release file of the JDK (bin/../release) has the version, which saves starting a JVM for -version. A java that
# is a link (update-alternatives, Homebrew) is followed to the JDK it belongs to, which has the release file.
camel_java_major() {
  _cjm_ver=
  _cjm_java=$1
  _cjm_hops=0
  while [ -h "$_cjm_java" ] && [ "$_cjm_hops" -lt 10 ]; do
    _cjm_link=`readlink "$_cjm_java" 2>/dev/null` || break
    case "$_cjm_link" in
      /*) _cjm_java=$_cjm_link ;;
      *) _cjm_java=`dirname "$_cjm_java"`/$_cjm_link ;;
    esac
    _cjm_hops=$((_cjm_hops + 1))
  done
  _cjm_release=`dirname "$_cjm_java"`/../release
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

# Return 0 and set JAVACMD (and JAVA_MAJOR) when $1 is an existing, executable, Java >= CAMEL_MIN_JAVA launcher.
camel_try_java() {
  [ -n "$1" ] || return 1
  [ -x "$1" ] || return 1
  _ctj_major=`camel_java_major "$1"` || return 1
  [ -n "$_ctj_major" ] || return 1
  { [ "$_ctj_major" -ge "$CAMEL_MIN_JAVA" ]; } 2>/dev/null || return 1
  JAVACMD="$1"
  JAVA_MAJOR="$_ctj_major"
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

# The short commands, which read or send a little and end.
SHORT_COMMAND=false
case "$1" in
  ps|get|doc|log|cmd|version|validate|stop|catalog) SHORT_COMMAND=true ;;
esac

# Class data sharing: the JVM keeps the classes that a command loads in an archive (one per command, Camel version
# and install directory, in the cache directory of the user), which it creates when the command runs the first time,
# or again when the JDK changed, so the command starts faster from then on. CAMEL_CDS=false turns it off, and so
# do CDS or AOT options of JAVA_OPTS. A JVM without CDS (OpenJ9) ignores the options.
#
# On Java 25 or newer, the short commands use an AOT cache instead (JEP 483), which starts them faster still. The first
# run of a command records what it loads (the JVM prints what it has to say on the error output in that run, so the
# output of the command stays clean), the second run creates the cache in the background, and the runs after use it.
# A run while another records runs without. When the JVM cannot use the cache (the JDK, the JARs or JAVA_OPTS
# changed), it writes why in <command>.aotlog, and the next run records again. When a recording or the creation fails,
# the next run records again; when that fails too, the command uses the CDS archive. CDS or AOT options of
# JAVA_OPTS, JDK_JAVA_OPTIONS or JAVA_TOOL_OPTIONS, with which the JVM does not start with an AOT cache, turn the AOT
# cache off.
CDS_FILE=
AOT_CACHE=
AOT_LOG=
AOT_RECORD=
AOT_CREATE=
camel_cds_file() {
  [ "$CAMEL_CDS" != "false" ] && [ -n "$LAUNCHER_JAR" ] || return 1
  case "$JAVA_OPTS" in *Xshare*|*SharedArchiveFile*|*AOTCache*|*AOTMode*|*AOTConfiguration*) return 1 ;; esac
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
  if $SHORT_COMMAND && camel_aot_allowed && { [ "$JAVA_MAJOR" -ge 25 ]; } 2>/dev/null; then
    camel_aot_cache "$_cds_cache/camel-cli/aot/$_cds_version/$_cds_install_hash/java-$JAVA_MAJOR" && return 0
  fi
  _cds_dir="$_cds_cache/camel-cli/cds/$_cds_version/$_cds_install_hash"
  # the JVM does not start when the directory of the archive is missing
  mkdir -p "$_cds_dir" 2>/dev/null && [ -w "$_cds_dir" ] || return 1
  CDS_FILE="$_cds_dir/$_cds_cmd.jsa"
  # the JVM does not replace an empty archive (one it stopped writing)
  if [ -f "$CDS_FILE" ] && [ ! -s "$CDS_FILE" ]; then
    rm -f "$CDS_FILE"
  fi
}

# The JVM does not start with an AOT cache and these options, wherever they come from.
camel_aot_allowed() {
  case "$JAVA_OPTS $JDK_JAVA_OPTIONS $JAVA_TOOL_OPTIONS" in
    *Xshare*|*SharedArchiveFile*|*SharedClassListFile*|*DumpLoadedClassList*|*AutoCreateSharedArchive*) return 1 ;;
    *AOTCache*|*AOTMode*|*AOTConfiguration*) return 1 ;;
  esac
}

# A recording or a creation failed: the first time the next run records again, and the second time the command uses
# the CDS archive from then on (return 1).
camel_aot_failed() {
  if [ -f "$_aot.aotfail" ]; then
    rm -f "$_aot.aotfail"
    : >"$_aot.noaot"
    return 1
  fi
  : >"$_aot.aotfail"
}

# Choose what the AOT cache of the command in the directory $1 needs in this run: use the cache, record a
# configuration, or create the cache from one. Return 1 to use the CDS archive instead.
camel_aot_cache() {
  mkdir -p "$1" 2>/dev/null && [ -w "$1" ] || return 1
  _aot="$1/$_cds_cmd"
  # a recording or a creation failed before
  [ -f "$_aot.noaot" ] && return 1
  # the JVM could not use the cache in the last run
  if [ -s "$_aot.aotlog" ]; then
    rm -f "$_aot.aot" "$_aot.aotlog"
  fi
  if [ -s "$_aot.aot" ]; then
    AOT_CACHE="$_aot.aot"
    AOT_LOG="$_aot.aotlog"
    # what is left of a recording that ran at the same time as the creation
    if [ -f "$_aot.aotconf" ] || [ -f "$_aot.recording" ]; then
      rm -f "$_aot.aotconf" "$_aot.recording"
    fi
    return 0
  fi
  # Another run creates the cache now: run without it. A configuration that is older than a minute is what is left of
  # a creation that was stopped.
  for _aot_busy in "$_aot".*.aotconf; do
    if [ -f "$_aot_busy" ]; then
      [ -n "`find "$_aot_busy" -mmin -1 2>/dev/null`" ] && return 0
      rm -f "$_aot_busy"
    fi
  done
  if [ -s "$_aot.aotconf" ]; then
    # Take the configuration (another run may want it too), and create the cache from it in the background. This run
    # uses no cache.
    rm -f "$_aot.recording"
    if mv -f "$_aot.aotconf" "$_aot.$$.aotconf" 2>/dev/null; then
      AOT_CREATE="$_aot"
    fi
    return 0
  fi
  if [ -f "$_aot.recording" ]; then
    # Another run records now (the marker has the id of its process, which is the JVM): run without the cache. The
    # JVM writes the configuration when it ends. A marker without an id is one that is being written.
    _aot_pid=`cat "$_aot.recording" 2>/dev/null`
    if [ -n "$_aot_pid" ]; then
      kill -0 "$_aot_pid" 2>/dev/null && return 0
    elif [ -n "`find "$_aot.recording" -mmin -1 2>/dev/null`" ]; then
      return 0
    fi
    # the run that recorded ended without a configuration (it was killed, or the JVM cannot record)
    rm -f "$_aot.recording" "$_aot.aotconf"
    camel_aot_failed || return 1
  fi
  # Record, unless another run that starts at the same time records (it created the marker first). This process
  # becomes the JVM (exec), so the marker has its id.
  if (set -C && echo $$ >"$_aot.recording") 2>/dev/null; then
    AOT_RECORD="$_aot.aotconf"
  fi
  return 0
}
camel_cds_file "$1" || CDS_FILE=

# The short commands run with the C1 compiler only: they end before the C2 compiler pays off, and start faster with
# half the CPU. The other commands (run, dev, the TUI, the shell, the MCP server, export...) keep C2, and an
# integration a command starts does not inherit the option. JIT options of JAVA_OPTS (such as
# -XX:TieredStopAtLevel=4) turn it off. A JVM without the option (OpenJ9) ignores it.
JIT_OPTS=
if $SHORT_COMMAND; then
  case "$JAVA_OPTS" in
    *TieredStopAtLevel*|*TieredCompilation*|*-Xint*|*-Xcomp*) ;;
    *) JIT_OPTS="-XX:TieredStopAtLevel=1" ;;
  esac
fi

# For Cygwin, switch paths to Windows format before running java
if $cygwin; then
  [ -n "$LAUNCHER_JAR" ] && LAUNCHER_JAR=`cygpath --path --windows "$LAUNCHER_JAR"`
  [ -n "$CDS_FILE" ] && CDS_FILE=`cygpath --path --windows "$CDS_FILE"`
  [ -n "$AOT_CACHE" ] && AOT_CACHE=`cygpath --path --windows "$AOT_CACHE"`
  [ -n "$AOT_LOG" ] && AOT_LOG=`cygpath --path --windows "$AOT_LOG"`
  [ -n "$AOT_RECORD" ] && AOT_RECORD=`cygpath --path --windows "$AOT_RECORD"`
  [ -n "$JAVA_HOME" ] && JAVA_HOME=`cygpath --path --windows "$JAVA_HOME"`
  [ -n "$HOME" ] && HOME=`cygpath --path --windows "$HOME"`
  [ -n "$BASEDIR" ] && BASEDIR=`cygpath --path --windows "$BASEDIR"`
  [ -n "$REPO" ] && REPO=`cygpath --path --windows "$REPO"`
fi

# Set JVM options if specified
if [ -z "$JAVA_OPTS" ]; then
  JAVA_OPTS="-Xmx512m"
fi

# Create the AOT cache in the background, with the options of the command (the JVM uses a cache only with the same
# heap and object layout options), to a file of its own that it renames when complete, so a run at the same time
# never reads half a cache. It holds none of the streams of the command, so `camel get --json | jq` is not kept
# waiting.
if [ -n "$AOT_CREATE" ]; then
  _aot_conf="$AOT_CREATE.$$.aotconf"
  _aot_new="$AOT_CREATE.$$.aot"
  if $cygwin; then
    _aot_conf=`cygpath --path --windows "$_aot_conf"`
    _aot_new=`cygpath --path --windows "$_aot_new"`
  fi
  (
    if "$JAVACMD" $JAVA_OPTS -XX:AOTMode=create "-XX:AOTConfiguration=$_aot_conf" "-XX:AOTCache=$_aot_new" \
        -cp "$LAUNCHER_JAR" && [ -s "$AOT_CREATE.$$.aot" ] && mv -f "$AOT_CREATE.$$.aot" "$AOT_CREATE.aot"; then
      rm -f "$AOT_CREATE.aotfail"
    else
      # The configuration may come from a run with other heap options, or from another JDK of the same major: the next
      # run records again, the first time.
      _aot="$AOT_CREATE"
      camel_aot_failed
    fi
    rm -f "$AOT_CREATE.$$.aotconf" "$AOT_CREATE.$$.aot"
  ) </dev/null >/dev/null 2>&1 &
fi

if [ -n "$AOT_CACHE" ]; then
  # quietly without the cache when the JVM cannot use it, and why in the log, which the next run reads
  exec "$JAVACMD" $JAVA_OPTS $JIT_OPTS "-XX:AOTCache=$AOT_CACHE" "-Xlog:aot*=off" \
    "-Xlog:aot=error:file=\"$AOT_LOG\"::filecount=0" -jar "$LAUNCHER_JAR" "$@"
elif [ -n "$AOT_RECORD" ]; then
  # the JVM would print that it recorded on the output of the command, so it prints on the error output (which also
  # has why the JVM did not start)
  exec "$JAVACMD" $JAVA_OPTS $JIT_OPTS -XX:AOTMode=record "-XX:AOTConfiguration=$AOT_RECORD" "-Xlog:aot*=off" \
    -XX:+DisplayVMOutputToStderr -jar "$LAUNCHER_JAR" "$@"
fi
exec "$JAVACMD" $JAVA_OPTS $JIT_OPTS ${CDS_FILE:+-XX:+AutoCreateSharedArchive} ${CDS_FILE:+"-XX:SharedArchiveFile=$CDS_FILE"} \
  ${CDS_FILE:+"-Xlog:cds*=off"} -jar "$LAUNCHER_JAR" "$@"
