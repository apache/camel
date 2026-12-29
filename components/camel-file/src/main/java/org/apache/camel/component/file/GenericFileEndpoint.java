/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.component.file;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.apache.camel.Component;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.Expression;
import org.apache.camel.ExpressionIllegalSyntaxException;
import org.apache.camel.LoggingLevel;
import org.apache.camel.Message;
import org.apache.camel.Predicate;
import org.apache.camel.Processor;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.file.strategy.FileMoveExistingStrategy;
import org.apache.camel.spi.BrowsableEndpoint;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.spi.IdempotentRepository;
import org.apache.camel.spi.Language;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.ScheduledPollEndpoint;
import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Base class for file endpoints
 */
public abstract class GenericFileEndpoint<T> extends ScheduledPollEndpoint implements BrowsableEndpoint {

    protected static final int DEFAULT_IDEMPOTENT_CACHE_SIZE = 1000;
    protected static final int DEFAULT_IN_PROGRESS_CACHE_SIZE = 50000;
    // the read locks that add the key to the idempotent repository of the endpoint when they acquire the lock
    private static final Set<String> IDEMPOTENT_READ_LOCKS = Set.of("idempotent", "idempotent-changed", "idempotent-rename");

    private static final Logger LOG = LoggerFactory.getLogger(GenericFileEndpoint.class);
    /**
     * The file functions of the File Language, which read the file found: ${file:name}, ${date:file:yyyyMMdd},
     * ${date-with-timezone:file:yyyyMMdd z}, and the same as $simple{file:name}.
     */
    private static final Pattern FILE_FUNCTION = Pattern.compile("\\$(simple)?\\{(date(-with-timezone)?:)?file:");

    // common options

    @UriParam(label = "advanced", defaultValue = "true", description = "Automatically create missing directories in "
                                                                       + "the file's pathname. For the file consumer, that means creating the starting directory. For the file "
                                                                       + "producer, it means the directory the files should be written to.")
    protected boolean autoCreate = true;
    @UriParam(label = "advanced", defaultValue = "" + FileUtil.BUFFER_SIZE, description = "Buffer size in bytes used "
                                                                                          + "for writing files (or in case of FTP for downloading and uploading files).")
    protected int bufferSize = FileUtil.BUFFER_SIZE;
    @UriParam(description = "The charset (encoding) of the file content, such as UTF-8. The consumer uses it when the "
                            + "file content is read as text, and the producer writes text with this charset. When writing, "
                            + "Camel may have to read the whole message into memory to convert it to the charset, so do not "
                            + "use it with big messages. Use it only for text files: the producer reads the body as text and "
                            + "encodes it with the charset, which corrupts a binary file such as an image, a zip or a PDF file.")
    protected String charset;
    @UriParam(javaType = "java.lang.String", description = "The file name, as an expression such as the File Language. "
                                                           + "Consumer: only the file with exactly this name is consumed, as the "
                                                           + "name is not a pattern (use antInclude or include to consume the files "
                                                           + "that match a pattern); for example consume the file of today with "
                                                           + "mydata-${date:now:yyyyMMdd}.txt. Producer: the name of the file to "
                                                           + "write; when set, it is used instead of the CamelFileName header, unless "
                                                           + "that header holds an org.apache.camel.Expression (a String header is "
                                                           + "used as it is, not evaluated). A String value of this option is "
                                                           + "evaluated with the File Language, and an Expression object as it is. The "
                                                           + "producer also supports the CamelOverruleFileName header, which takes "
                                                           + "precedence over the CamelFileName header and is used only once, so "
                                                           + "CamelFileName does not have to be stored and restored around the "
                                                           + "producer.")
    protected Expression fileName;
    // whether the fileName uses the file functions: poll and pollEnrich then evaluate it for each file found, else on the
    // message they enrich (CAMEL-25792)
    private boolean fileNameUsesFileFunctions = true;
    // the fileName option when it is a fixed name (no expression), to warn when it has wildcards
    private String staticFileName;
    @UriParam(description = "The name of the done file, an empty file that marks a file as complete. Producer: after "
                            + "the file is written, the done file is written in the same directory. Consumer: a file is "
                            + "only consumed when its done file exists in the same directory, and the done file is deleted "
                            + "once the file is consumed (unless noop=true). The name is either a fixed name, or uses the "
                            + "placeholders ${file:name} and ${file:name.noext}, which are the only ones supported; the "
                            + "consumer supports the fixed part of the name either as a prefix or as a suffix, not both.")
    @Metadata(supportSimpleExpression = true)
    protected String doneFileName;

    @UriParam(label = "advanced", defaultValue = "100",
              description = "Maximum number of messages to keep in memory available for browsing. Use 0 for unlimited.")
    private int browseLimit = 100;

    // producer options

    @UriParam(label = "producer", description = "Whether to strip the leading paths from the file name, so only the "
                                                + "name of the file is left. The consumer then sets the CamelFileName header to the "
                                                + "name only, and the producer strips the paths from the name it writes (from the "
                                                + "fileName option or the CamelFileName header). For example, files consumed "
                                                + "recursively from subdirectories are then all written in a single directory.")
    protected boolean flatten;
    @UriParam(label = "producer", defaultValue = "Override", description = "What to do when a file with the same name "
                                                                           + "already exists:<p>"
                                                                           + " - Override - replaces the existing file (the default).<p>"
                                                                           + " - Append - adds the content to the existing file.<p>"
                                                                           + " - Fail - fails with a GenericFileOperationFailedException.<p>"
                                                                           + " - Ignore - keeps the existing file and writes nothing, without "
                                                                           + "failing.<p>"
                                                                           + " - Move - moves the existing file to the name given by the moveExisting "
                                                                           + "option (which must be set) before writing the file. The "
                                                                           + "eagerDeleteTargetFile option controls what happens when a file already "
                                                                           + "exists at that name.<p>"
                                                                           + " - TryRename - only used with tempFileName or tempPrefix: renames the "
                                                                           + "temporary file to the real name without checking whether a file "
                                                                           + "exists, which can be faster on some file systems and FTP servers.")
    protected GenericFileExist fileExist = GenericFileExist.Override;
    @UriParam(label = "producer", description = "This option is used to write the file using a temporary name and "
                                                + "then, after the write is complete, rename it to the real name. Can be used to identify files being "
                                                + "written and also avoid consumers (not using exclusive read locks) reading in progress files. Is often "
                                                + "used by FTP when uploading big files.")
    protected String tempPrefix;
    @UriParam(label = "producer", javaType = "java.lang.String", description = "The same as tempPrefix option but "
                                                                               + "offering a more fine grained control on the naming of the temporary filename as it uses the File "
                                                                               + "Language. The location for tempFilename is relative to the final file location in the option "
                                                                               + "'fileName', not the target directory in the base uri. For example if option fileName includes a "
                                                                               + "directory prefix: dir/finalFilename then tempFileName is relative to that subdirectory dir.")
    protected Expression tempFileName;
    @UriParam(label = "producer,advanced", defaultValue = "true", description = "Whether to delete an existing target "
                                                                                + "file before the temporary file is written, when fileExist=Override is "
                                                                                + "used with tempFileName or tempPrefix. Set it to false to keep the "
                                                                                + "existing target file while the temporary file is written, for example "
                                                                                + "when writing big files: the target file is then deleted just before the "
                                                                                + "temporary file is renamed to it. With fileExist=Move, it also controls "
                                                                                + "what happens when a file already exists at the name given by "
                                                                                + "moveExisting: true deletes that file before the move, false fails the "
                                                                                + "move with an exception.")
    protected boolean eagerDeleteTargetFile = true;
    @UriParam(label = "producer,advanced", description = "Whether to set the last modified timestamp of the written file "
                                                         + "to the value of the CamelFileLastModified header (a java.util.Date or a long), "
                                                         + "for example to keep the timestamp of the source file. Nothing is set when the "
                                                         + "header is missing. Only used by the file component.")
    protected boolean keepLastModified;
    @UriParam(label = "producer,advanced", description = "Whether a message with a null body can be written. If true, "
                                                         + "an empty file is written: an existing file is truncated with "
                                                         + "fileExist=Override, and left unchanged with fileExist=Append. If false, a "
                                                         + "null body fails with a GenericFileOperationFailedException.")
    protected boolean allowNullBody;
    @UriParam(label = "common", defaultValue = "true", description = "Used for jailing (restricting) writing files "
                                                                     + "to the starting directory (and sub) only. This is enabled by default to not allow Camel to write files "
                                                                     + "to outside directories (to be more secured out of the box). You can turn this off to allow writing "
                                                                     + "files to directories outside the starting directory, such as parent or root folders. For consumers "
                                                                     + "that use a localWorkDirectory, this also restricts the downloaded files to stay within the configured "
                                                                     + "localWorkDirectory.")
    protected boolean jailStartingDirectory = true;
    @UriParam(label = "producer", description = "Characters (text) to write after the content of each message, such as "
                                                + "a new line or another separator between the messages. Only used with "
                                                + "fileExist=Append. For a new line, carriage return or tab, use \\n, \\r or "
                                                + "\\t (a backslash and the letter).")
    protected String appendChars;
    @UriParam(label = "producer",
              enums = "MD2,MD5,SHA_1,SHA_224,SHA_256,SHA_384,SHA_512,SHA_512_224,SHA_512_256,SHA3_224,SHA3_256,SHA3_384,SHA3_512",
              description = "The algorithm of a checksum to calculate from the content of the written file. The checksum is "
                            + "set in the CamelFileChecksum header (and written to a checksum file, see checksumWriteFile). "
                            + "The name is passed to java.security.MessageDigest, which accepts names such as MD5, SHA-1, "
                            + "SHA-256 or SHA3-256.")
    protected String checksumFileAlgorithm;
    @UriParam(label = "producer", defaultValue = "true",
              description = "Whether to also write the checksum to a file, when checksumFileAlgorithm is set. The checksum "
                            + "file is written in the same directory as the file, with the algorithm as extension (for "
                            + "example hello.txt.MD5 with checksumFileAlgorithm=MD5).")
    protected boolean checksumWriteFile = true;

    // consumer options

    @UriParam
    protected GenericFileConfiguration configuration;
    @UriParam(label = "consumer,advanced",
              description = "A pluggable " + "org.apache.camel.component.file.GenericFileProcessStrategy "
                            + "allowing you to implement your own readLock option or similar. Can also be used when special conditions "
                            + "must be met before a file can be consumed, such as a special ready file exists. If this option is set "
                            + "then the readLock option does not apply.")
    protected GenericFileProcessStrategy<T> processStrategy;
    @UriParam(label = "consumer,advanced", description = "A custom org.apache.camel.spi.IdempotentRepository that keeps "
                                                         + "track of the files being consumed, so that a later poll does not pick up a file "
                                                         + "that is still in progress. By default, a memory based repository (of up to "
                                                         + "50000 entries) is used.")
    protected IdempotentRepository inProgressRepository
            = MemoryIdempotentRepository.memoryIdempotentRepositoryFifo(DEFAULT_IN_PROGRESS_CACHE_SIZE);
    @UriParam(label = "consumer,advanced", description = "A local directory to download the remote files into, so their "
                                                         + "content is stored in local files instead of in memory. Useful to save memory "
                                                         + "when consuming very big files. Not used by the file component.")
    protected String localWorkDirectory;
    @UriParam(label = "consumer", description = "If true, the consumer leaves the file in place: it does not move or delete "
                                                + "the file after it is processed (preMove and moveFailed still apply, and "
                                                + "delete=true takes precedence over noop). Good for "
                                                + "read-only data or ETL. noop=true also turns on idempotent (unless idempotent is "
                                                + "set), so the same files are not consumed over and over again.")
    protected boolean noop;
    @UriParam(label = "consumer", description = "Whether to also consume the files in all the subdirectories of the starting "
                                                + "directory (see minDepth and maxDepth).")
    protected boolean recursive;
    @UriParam(label = "consumer", description = "If true, the file is deleted after it is processed successfully. Cannot be "
                                                + "combined with move.")
    protected boolean delete;
    @UriParam(label = "consumer", enums = "true,false,name,-name,modified,-modified,size,-size",
              description = "When pre-sort is enabled then the consumer will sort the file and "
                            + "directory names during polling, that was retrieved from the file system. You may want to do this in "
                            + "case you need to operate on the files in a sorted order. The pre-sort is executed before the consumer "
                            + "starts to filter, and accept files to process by Camel. This option is default=false meaning disabled. "
                            + "The following values are supported: name (sort by file name), modified (sort by last-modified timestamp), "
                            + "size (sort by file size). To sort in descending (reverse) order, prefix the value with a minus sign "
                            + "(e.g., -modified to sort newest first). The value true is an alias for name (backward compatible).")
    protected String preSort;
    @UriParam(label = "consumer,filter", description = "The maximum number of files to consume in one poll. 0 or "
                                                       + "negative (the default) means no limit. Can be used, for example, to avoid "
                                                       + "picking up thousands of files at once when the server starts. With "
                                                       + "eagerMaxMessagesPerPoll=true (the default) the limit applies while the files "
                                                       + "are scanned, before any sorting: with 100000 files and "
                                                       + "maxMessagesPerPoll=500, the first 500 files found are taken and then sorted. "
                                                       + "Set eagerMaxMessagesPerPoll=false to scan and sort all the files first, and "
                                                       + "then take the limit.")
    protected int maxMessagesPerPoll;
    @UriParam(label = "consumer,filter", defaultValue = "true", description = "Allows for controlling whether the "
                                                                              + "limit from maxMessagesPerPoll is eager or not. If eager then the limit is during the scanning of files, "
                                                                              + "and the file, sftp, mina-sftp and smb consumers stop reading the directory once the limit is hit, "
                                                                              + "unless preSort or doneFileName is used, as they need the whole directory. "
                                                                              + "Where as false would scan all files, and then perform sorting. Setting this option to false allows for "
                                                                              + "sorting all files first, and then limit the poll. Mind that this requires a higher memory usage as all "
                                                                              + "file details are in memory to perform the sorting.")
    protected boolean eagerMaxMessagesPerPoll = true;
    @UriParam(label = "consumer,filter", defaultValue = "" + Integer.MAX_VALUE,
              description = "The maximum depth to traverse when recursively processing a directory. maxDepth=1 means "
                            + "only the starting directory.")
    protected int maxDepth = Integer.MAX_VALUE;
    @UriParam(label = "consumer,filter", description = "The minimum depth to start processing when recursively "
                                                       + "processing a directory. Using minDepth=1 means the base directory. Using minDepth=2 means the first "
                                                       + "sub directory.")
    protected int minDepth;
    @UriParam(label = "consumer,filter", description = "Includes only the files whose name matches this regular "
                                                       + "expression (matched ignoring the case). It is a regular expression, not a "
                                                       + "wildcard: use antInclude for wildcards, or includeExt to include files by "
                                                       + "extension. When the expression has characters such as the plus sign, set it "
                                                       + "with RAW() in an endpoint URI.")
    protected String include;
    @UriParam(label = "consumer,filter", description = "Excludes the files whose name matches this regular expression "
                                                       + "(matched ignoring the case). Takes precedence over include. It is a regular "
                                                       + "expression, not a wildcard: use antExclude for wildcards, or excludeExt to "
                                                       + "exclude files by extension. When the expression has characters such as the "
                                                       + "plus sign, set it with RAW() in an endpoint URI.")
    protected String exclude;
    @UriParam(label = "consumer,filter",
              description = "Includes only the files with one of these extensions (ignoring the case), separated by comma, for"
                            + " example includeExt=txt,xml. A file matches when its name ends with a dot and the extension, so"
                            + " both includeExt=gz and includeExt=tar.gz match mydata.tar.gz. For more flexibility use the"
                            + " include and exclude options.")
    protected String includeExt;
    @UriParam(label = "consumer,filter",
              description = "Excludes the files with one of these extensions (ignoring the case), separated by comma, for"
                            + " example excludeExt=bak,dat. A file matches when its name ends with a dot and the extension, so"
                            + " both excludeExt=gz and excludeExt=tar.gz match mydata.tar.gz. For more flexibility use the"
                            + " include and exclude options.")
    protected String excludeExt;
    @UriParam(label = "consumer,filter", javaType = "java.lang.String", description = "Expression (such as Simple "
                                                                                      + "Language) used to dynamically set the filename when moving it after processing. To move files into "
                                                                                      + "a .done subdirectory just enter .done.")
    protected Expression move;
    @UriParam(label = "consumer", javaType = "java.lang.String", description = "Sets the move failure expression "
                                                                               + "based on Simple language. For example, to move files into a .error subdirectory use: .error. Note: "
                                                                               + "When moving the files to the fail location Camel will handle the error and will not pick up the "
                                                                               + "file again.")
    protected Expression moveFailed;
    @UriParam(label = "consumer", javaType = "java.lang.String", description = "Expression (such as File Language) "
                                                                               + "used to dynamically set the filename when moving it before processing. For example to move in-progress "
                                                                               + "files into the order directory set this value to order.")
    protected Expression preMove;
    @UriParam(label = "producer", javaType = "java.lang.String", description = "Expression (such as File Language) "
                                                                               + "used to compute file name to use when fileExist=Move is configured. To move files into a backup "
                                                                               + "subdirectory just enter backup. This option only supports the following File Language tokens: "
                                                                               + "\"file:name\", \"file:name.ext\", \"file:name.noext\", \"file:onlyname\", \"file:onlyname.noext\", "
                                                                               + "\"file:ext\", and \"file:parent\". Notice the \"file:parent\" is not supported by the FTP component, "
                                                                               + "as the FTP component can only move any existing files to a relative directory based on current dir "
                                                                               + "as base.")
    protected Expression moveExisting;
    @UriParam(label = "producer,advanced", description = "A custom FileMoveExistingStrategy that moves the existing file "
                                                         + "when fileExist=Move is used. By default, the component uses its own "
                                                         + "implementation, which moves the file to the name computed by moveExisting.")
    protected FileMoveExistingStrategy moveExistingFileStrategy;
    @UriParam(label = "consumer,filter", defaultValue = "false", description = "Option to use the Idempotent "
                                                                               + "Consumer EIP pattern to let Camel skip already processed files. Will by default use a memory based "
                                                                               + "LRUCache that holds 1000 entries. If noop=true then idempotent will be enabled as well to avoid "
                                                                               + "consuming the same files over and over again. Setting only idempotentRepository or "
                                                                               + "idempotentKey does not turn it on.")
    protected Boolean idempotent;
    @UriParam(label = "consumer,filter", javaType = "java.lang.Boolean", defaultValue = "true",
              description = "Sets whether to eagerly add the filename to the idempotent repository or wait until the exchange is complete."
                            + " Does not apply with an idempotent read lock (readLock=idempotent, idempotent-changed or"
                            + " idempotent-rename), which adds the filename when it acquires the lock.")
    private Boolean idempotentEager = Boolean.TRUE;
    @UriParam(label = "consumer,filter", javaType = "java.lang.String", description = "To use a custom idempotent "
                                                                                      + "key. By default the absolute path of the file is used. You can use the File Language, for example to "
                                                                                      + "use the file name and file size, you can do: idempotentKey=${file:name}-${file:size}. "
                                                                                      + "It is used only with idempotent=true (noop=true turns it on), or by an idempotent read "
                                                                                      + "lock (readLock=idempotent, idempotent-changed or idempotent-rename) of the file component.")
    protected Expression idempotentKey;
    @UriParam(label = "consumer,filter", description = "A pluggable repository org.apache.camel.spi.IdempotentRepository "
                                                       + "which by default use MemoryIdempotentRepository if none is specified and idempotent is true. "
                                                       + "It is used only with idempotent=true (noop=true turns it on), or by an idempotent read lock "
                                                       + "(readLock=idempotent, idempotent-changed or idempotent-rename) of the file component. "
                                                       + "Set without them, it does not skip any file.")
    protected IdempotentRepository idempotentRepository;
    @UriParam(label = "consumer,filter",
              description = "Pluggable filter as a org.apache.camel.component.file.GenericFileFilter "
                            + "class. Will skip files if filter returns false in its accept() method.")
    protected GenericFileFilter<T> filter;
    @UriParam(label = "consumer,filter", javaType = "java.lang.String",
              description = "A File Language predicate that filters the subdirectories to scan with recursive=true: only "
                            + "the directories for which it is true are scanned. For example, to scan only the directory of "
                            + "today: ${file:onlyname} == ${date:now:yyyyMMdd}")
    protected Predicate filterDirectory;
    @UriParam(label = "consumer,filter", javaType = "java.lang.String",
              description = "A File Language predicate that filters the files: only the files for which it is true are "
                            + "consumed. For example, to filter on the file extension: ${file:ext} == 'txt'")
    protected Predicate filterFile;
    @UriParam(label = "consumer,filter", defaultValue = "true",
              description = "Whether the antInclude and antExclude patterns are matched case sensitive.")
    protected boolean antFilterCaseSensitive = true;
    protected volatile AntFilter antFilter;
    @UriParam(label = "consumer,filter",
              description = "Includes only the files whose path, relative to the starting directory, matches one of these"
                            + " Ant style patterns, such as **/*.txt. Separate several patterns with a comma.")
    protected String antInclude;
    @UriParam(label = "consumer,filter",
              description = "Excludes the files whose path, relative to the starting directory, matches one of these Ant"
                            + " style patterns, such as **/*.bak. Separate several patterns with a comma. Takes precedence"
                            + " over antInclude.")
    protected String antExclude;
    @UriParam(label = "consumer,sort",
              description = "Pluggable sorter as a java.util.Comparator class that compares "
                            + "org.apache.camel.component.file.GenericFile objects.")
    protected Comparator<GenericFile<T>> sorter;
    @UriParam(label = "consumer,sort", javaType = "java.lang.String",
              description = "Sorts the files with File Language expressions, such as sortBy=file:name. Separate several"
                            + " groups with a semicolon to sort by the next group when the previous one is equal, such as"
                            + " sortBy=file:modified;file:name. Prefix a group with reverse: to sort it in reverse order,"
                            + " and with ignoreCase: to compare text ignoring the case (reverse: comes first when both"
                            + " are used).")
    @Metadata(supportSimpleExpression = true)
    protected Comparator<Exchange> sortBy;
    @UriParam(label = "consumer,sort", description = "To shuffle the list of files (sort in random order)")
    protected boolean shuffle;
    @UriParam(label = "consumer,lock", defaultValue = "none",
              enums = "none,markerFile,fileLock,rename,changed,idempotent,idempotent-changed,idempotent-rename",
              description = "Used by the consumer to only pick up a file that is not in progress (being written), by "
                            + "first getting an exclusive read lock on it. The consumer waits until the lock is granted "
                            + "(see readLockTimeout). The supported read locks are:<p>"
                            + " - none - No read lock is used.<p>"
                            + " - markerFile - Camel creates a marker file (the file name with the .camelLock "
                            + "extension), and does not pick up a file that already has one.<p>"
                            + " - changed - Uses the file length and modification timestamp to detect whether the file "
                            + "is still being written. It takes at least readLockCheckInterval to decide, so it cannot "
                            + "consume files as fast as the others, but it can be more reliable, as the JDK IO API cannot "
                            + "always detect whether another process is using a file.<p>"
                            + " - fileLock - Uses java.nio.channels.FileLock. Not supported on Windows. Avoid it on a "
                            + "remote file system mounted as a share, unless that file system supports distributed file "
                            + "locks.<p>"
                            + " - rename - Tries to rename the file, to test whether it can get an exclusive read "
                            + "lock.<p>"
                            + " - idempotent - Uses the idempotentRepository as the read lock. This supports clustering "
                            + "if the idempotent repository implementation does.<p>"
                            + " - idempotent-changed - Combines the idempotentRepository and changed as the read lock. "
                            + "This supports clustering if the idempotent repository implementation does.<p>"
                            + " - idempotent-rename - Combines the idempotentRepository and rename as the read lock. "
                            + "This supports clustering if the idempotent repository implementation does.<p>"
                            + " Not all read locks suit a cluster, where consumers on several nodes compete for the same "
                            + "files on a shared file system. markerFile creates the marker file with a close to atomic "
                            + "operation, but this is not guaranteed to work in a cluster. fileLock may work better, but the "
                            + "file system must support distributed file locks. The idempotent read locks support "
                            + "clustering if the idempotent repository does, such as the ones of the Hazelcast or "
                            + "Infinispan components.")
    protected String readLock = "none";
    @UriParam(label = "consumer,lock", defaultValue = "1000",
              description = "The interval in millis between the attempts to acquire the read lock, for the read locks "
                            + "that retry (changed, fileLock and rename, and also idempotent-changed and idempotent-rename "
                            + "of the file component). For example, set a higher interval with readLock=changed to cater "
                            + "for slow writes. readLockTimeout must be higher than readLockCheckInterval; as a rule of thumb, make "
                            + "the timeout at least 2 or 3 times the interval, so the read lock has enough time to be "
                            + "acquired before the timeout.")
    protected long readLockCheckInterval = 1000;
    @UriParam(label = "consumer,lock", defaultValue = "10000",
              description = "The timeout in millis to acquire the read lock. When the lock is not granted within the "
                            + "timeout, the file is skipped and tried again on the next poll. 0 or lower waits forever. "
                            + "Used by the changed, fileLock and rename read locks (and also idempotent-changed and "
                            + "idempotent-rename of the file component). readLockTimeout must be higher than readLockCheckInterval; "
                            + "as a rule of thumb, make the timeout at least 2 or 3 times the interval, so the read lock "
                            + "has enough time to be acquired before the timeout.")
    protected long readLockTimeout = 10000;
    @UriParam(label = "consumer,lock", defaultValue = "true",
              description = "Whether the changed, fileLock and rename read locks also create a marker file, to keep other "
                            + "processes from picking up the same files. Set it to false, for example, to not write marker "
                            + "files to the file system. Only used by the file component.")
    protected boolean readLockMarkerFile = true;
    @UriParam(label = "consumer,lock", defaultValue = "true",
              description = "Whether to delete, when the consumer starts, the marker files (.camelLock) left in the "
                            + "directory, for example after the JVM crashed. Used by the markerFile, changed and fileLock "
                            + "read locks; the fileLock read lock only does this when readLockMarkerFile is true. If false, "
                            + "a file with an orphaned marker file is not picked up; such a marker "
                            + "file may also belong to another node that reads the same shared directory.")
    protected boolean readLockDeleteOrphanLockFiles = true;
    @UriParam(label = "consumer,lock", defaultValue = "DEBUG",
              description = "The logging level of the message logged when a read lock cannot be acquired, for example "
                            + "OFF for no logging. Used by the read locks changed, fileLock, idempotent, "
                            + "idempotent-changed, idempotent-rename and rename.")
    protected LoggingLevel readLockLoggingLevel = LoggingLevel.DEBUG;
    @UriParam(label = "consumer,lock", defaultValue = "1",
              description = "The minimum length in bytes a file must have before the changed read lock (readLock=changed "
                            + "or idempotent-changed) acquires it. The default 1 means an empty file is not consumed; set "
                            + "0 to consume empty files.")
    protected long readLockMinLength = 1;
    @UriParam(label = "consumer,lock", defaultValue = "0",
              description = "The minimum age in millis a file must have before the changed read lock (readLock=changed or "
                            + "idempotent-changed) acquires it, for example readLockMinAge=300s for 5 minutes. When set, "
                            + "the read lock acquires a file as soon as it is older than this, without waiting for its "
                            + "length and timestamp to stay the same, which can make it faster.")
    protected long readLockMinAge;
    @UriParam(label = "consumer,lock", defaultValue = "true",
              description = "Used by the idempotent read locks (readLock=idempotent, idempotent-changed or "
                            + "idempotent-rename): whether to remove the key of the file from the idempotent repository "
                            + "when processing the file failed (rollback), so the file can be picked up again. If false, "
                            + "the key is confirmed instead, as on a commit. When a stop of the route cuts off the "
                            + "processing of the file, the key is always removed, unless preMove is used.")
    protected boolean readLockRemoveOnRollback = true;
    @UriParam(label = "consumer,lock",
              description = "Used by the idempotent read locks (readLock=idempotent, idempotent-changed or "
                            + "idempotent-rename): whether to remove the key of the file from the idempotent repository "
                            + "when the file was processed successfully (commit). By default the key is kept (confirmed), "
                            + "so another active node does not pick up the file due to a race condition; the idempotent "
                            + "repository can evict the key later, if it supports eviction. See also "
                            + "readLockIdempotentReleaseDelay.")
    protected boolean readLockRemoveOnCommit;
    @UriParam(label = "consumer,lock",
              description = "The delay in millis before the read lock of readLock=idempotent or idempotent-changed is "
                            + "released, that is, before the key of the file is removed from or confirmed in the "
                            + "idempotent repository on commit or rollback. In an active/active cluster with a shared "
                            + "idempotent repository, the delay widens the time in which the file counts as locked, so "
                            + "other nodes do not pick up the same file due to a race condition; this matters when the key "
                            + "is removed, as with readLockRemoveOnCommit=true. The delay blocks the thread, unless "
                            + "readLockIdempotentReleaseAsync is true or readLockIdempotentReleaseExecutorService is set. "
                            + "0 (the default) means no delay.")
    protected int readLockIdempotentReleaseDelay;
    @UriParam(label = "consumer,lock",
              description = "Whether the delayed release of readLockIdempotentReleaseDelay runs asynchronously on a "
                            + "scheduled thread pool, instead of blocking the thread for the delay.")
    protected boolean readLockIdempotentReleaseAsync;
    @UriParam(label = "consumer,lock",
              description = "The number of core threads of the scheduled thread pool that runs the delayed release "
                            + "tasks with readLockIdempotentReleaseAsync=true. Not used when "
                            + "readLockIdempotentReleaseExecutorService is set. Only raise it when updating the idempotent "
                            + "repository is slow, or there are a lot of files to process.")
    protected int readLockIdempotentReleaseAsyncPoolSize;
    @UriParam(label = "consumer,lock",
              description = "A custom (for example shared) scheduled thread pool that runs the delayed release tasks of "
                            + "readLockIdempotentReleaseDelay; setting it makes the release asynchronous.")
    protected ScheduledExecutorService readLockIdempotentReleaseExecutorService;
    @UriParam(label = "consumer,lock",
              description = "A custom org.apache.camel.component.file.GenericFileExclusiveReadLockStrategy to use as the"
                            + " read lock. When set, the readLock option is not used.")
    protected GenericFileExclusiveReadLockStrategy<T> exclusiveReadLockStrategy;
    @UriParam(label = "consumer,advanced",
              description = "A custom org.apache.camel.spi.ExceptionHandler that handles the exceptions thrown when the "
                            + "consumer completes a file, by a commit or a rollback (such as moving or deleting the file). "
                            + "By default, the exceptions are logged at WARN level and ignored.")
    protected ExceptionHandler onCompletionExceptionHandler;
    @UriParam(defaultValue = "false", label = "advanced",
              description = "Whether the consumer routes each file synchronously, so the poll waits until the route has "
                            + "finished with the file. By default, the consumer uses the asynchronous routing engine: when "
                            + "the route continues on another thread, the poll goes on with the next file.")
    private boolean synchronous;

    private Pattern includePattern;
    private Pattern excludePattern;

    protected GenericFileEndpoint() {
    }

    protected GenericFileEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
    }

    @Override
    public abstract GenericFileConsumer<T> createConsumer(Processor processor) throws Exception;

    @Override
    public abstract GenericFileProducer<T> createProducer() throws Exception;

    public abstract Exchange createExchange(GenericFile<T> file);

    public abstract String getScheme();

    public abstract char getFileSeparator();

    public abstract boolean isAbsolute(String name);

    public boolean isHiddenFilesEnabled() {
        return false;
    }

    /**
     * Return the file name that will be auto-generated for the given message if none is provided
     */
    public String getGeneratedFileName(Message message) {
        return StringHelper.sanitize(message.getMessageId());
    }

    /**
     * This implementation will <b>not</b> load the file content. Any file locking is neither in use by this
     * implementation.
     */
    @Override
    public List<Exchange> getExchanges() {
        return getExchanges(browseLimit, null);
    }

    @Override
    public List<Exchange> getExchanges(int limit, java.util.function.Predicate filter) {
        return getExchanges(limit, filter, false);
    }

    @Override
    public BrowseStatus getBrowseStatus(int limit) {
        List<Exchange> list = getExchanges(limit, null, true);
        long ts = 0;
        long ts2 = 0;
        if (!list.isEmpty()) {
            ts = list.get(0).getMessage().getHeader(Exchange.MESSAGE_TIMESTAMP, 0L, long.class);
            ts2 = list.get(list.size() - 1).getMessage().getHeader(Exchange.MESSAGE_TIMESTAMP, 0L, long.class);
        }
        return new BrowseStatus(list.size(), ts, ts2);
    }

    private List<Exchange> getExchanges(int limit, java.util.function.Predicate filter, boolean status) {
        final List<Exchange> answer = new ArrayList<>();

        GenericFileConsumer<?> consumer = null;
        try {
            // create a new consumer which can poll the exchanges we want to browse
            // do not provide a processor as we do some custom processing
            consumer = createConsumer(null);
            if (filter == null) {
                consumer.setMaxMessagesPerPoll(browseLimit);
            }
            if (status) {
                // optimize to not download files as we only want status
                consumer.setRetrieveFile(false);
            }
            final GenericFileConsumer gfc = consumer;
            consumer.setCustomProcessor(new Processor() {
                @Override
                public void process(Exchange exchange) throws Exception {
                    boolean include = true;
                    if (filter != null) {
                        include = filter.test(exchange);
                    }
                    if (include && answer.size() < browseLimit) {
                        if (!status) {
                            // ensure payload is downloaded (when not in status mode)
                            GenericFile<?> gf = exchange.getMessage().getBody(GenericFile.class);
                            if (gf != null) {
                                final String name = gf.getAbsoluteFilePath();
                                try {
                                    boolean downloaded = gfc.tryRetrievingFile(exchange, name, gf, name, gf);
                                    if (downloaded) {
                                        gf.getBinding().loadContent(exchange, gf);
                                        Object data = gf.getBody();
                                        if (data != null) {
                                            exchange.getMessage().setBody(data);
                                        }
                                    }
                                } catch (Exception e) {
                                    LOG.debug("Error trying to retrieve file: {} due to: {}. This exception is ignored.", name,
                                            e.getMessage(), e);
                                }
                            }
                        }
                        answer.add(exchange);
                    }
                }
            });
            // do not start scheduler, as we invoke the poll manually
            consumer.setStartScheduler(false);
            // start consumer
            ServiceHelper.startService(consumer);
            // invoke poll which performs the custom processing, so we can
            // browse the exchanges
            consumer.poll();
        } catch (Exception e) {
            throw RuntimeCamelException.wrapRuntimeCamelException(e);
        } finally {
            try {
                ServiceHelper.stopService(consumer);
            } catch (Exception e) {
                LOG.debug("Error stopping consumer used for browsing exchanges. This exception will be ignored", e);
            }
        }
        return answer;
    }

    /**
     * A strategy method to lazily create the file strategy
     */
    protected abstract GenericFileProcessStrategy<T> createGenericFileStrategy();

    public boolean isNoop() {
        return noop;
    }

    /**
     * If true, the consumer leaves the file in place: it does not move or delete the file after it is processed
     * (preMove and moveFailed still apply, and delete=true takes precedence over noop). Good for read-only data or ETL.
     * noop=true also turns on idempotent (unless idempotent is set), so the same files are not consumed over and over
     * again.
     */
    public void setNoop(boolean noop) {
        this.noop = noop;
    }

    public boolean isRecursive() {
        return recursive;
    }

    /**
     * Whether to also consume the files in all the subdirectories of the starting directory (see minDepth and
     * maxDepth).
     */
    public void setRecursive(boolean recursive) {
        this.recursive = recursive;
    }

    public String getInclude() {
        return include;
    }

    /**
     * Includes only the files whose name matches this regular expression (matched ignoring the case). It is a regular
     * expression, not a wildcard: use antInclude for wildcards, or includeExt to include files by extension. When the
     * expression has characters such as the plus sign, set it with RAW() in an endpoint URI.
     */
    public void setInclude(String include) {
        this.include = include;
        this.includePattern = compileFileNamePattern("include", include, "antInclude", "includeExt");
    }

    public Pattern getIncludePattern() {
        return includePattern;
    }

    public String getExclude() {
        return exclude;
    }

    /**
     * Excludes the files whose name matches this regular expression (matched ignoring the case). Takes precedence over
     * include. It is a regular expression, not a wildcard: use antExclude for wildcards, or excludeExt to exclude files
     * by extension. When the expression has characters such as the plus sign, set it with RAW() in an endpoint URI.
     */
    public void setExclude(String exclude) {
        this.exclude = exclude;
        this.excludePattern = compileFileNamePattern("exclude", exclude, "antExclude", "excludeExt");
    }

    /**
     * Compiles the regular expression of the include or exclude option. A wildcard such as *.xml is not a regular
     * expression and fails with only the message of the regex parser (Dangling meta character '*'), so the message says
     * what the option expects and which options take wildcards or extensions.
     */
    private static Pattern compileFileNamePattern(String option, String regex, String antOption, String extOption) {
        try {
            return Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
        } catch (PatternSyntaxException e) {
            // no cause: the binding of the option reports the message of the deepest cause, which must be this one
            throw new IllegalArgumentException(
                    e.getDescription() + (e.getIndex() >= 0 ? " near index " + e.getIndex() : "") + " in " + option + "="
                                               + regex + ": the " + option
                                               + " option is a regular expression matched against the file name, such as"
                                               + " .*\\.xml. For wildcards such as *.xml use the " + antOption
                                               + " option, or " + extOption + " to match the file extension.");
        }
    }

    public Pattern getExcludePattern() {
        return this.excludePattern;
    }

    public String getAntInclude() {
        return antInclude;
    }

    /**
     * Includes only the files whose path, relative to the starting directory, matches one of these Ant style patterns,
     * such as **&#47;*.txt. Separate several patterns with a comma.
     */
    public void setAntInclude(String antInclude) {
        this.antInclude = antInclude;
    }

    public String getAntExclude() {
        return antExclude;
    }

    /**
     * Excludes the files whose path, relative to the starting directory, matches one of these Ant style patterns, such
     * as **&#47;*.bak. Separate several patterns with a comma. Takes precedence over antInclude.
     */
    public void setAntExclude(String antExclude) {
        this.antExclude = antExclude;
    }

    public boolean isAntFilterCaseSensitive() {
        return antFilterCaseSensitive;
    }

    /**
     * Whether the antInclude and antExclude patterns are matched case sensitive.
     */
    public void setAntFilterCaseSensitive(boolean antFilterCaseSensitive) {
        this.antFilterCaseSensitive = antFilterCaseSensitive;
    }

    public AntFilter getAntFilter() {
        return antFilter;
    }

    public String getIncludeExt() {
        return includeExt;
    }

    /**
     * Includes only the files with one of these extensions (ignoring the case), separated by comma, for example
     * includeExt=txt,xml. A file matches when its name ends with a dot and the extension, so both includeExt=gz and
     * includeExt=tar.gz match mydata.tar.gz. For more flexibility use the include and exclude options.
     */
    public void setIncludeExt(String includeExt) {
        this.includeExt = includeExt;
    }

    public String getExcludeExt() {
        return excludeExt;
    }

    /**
     * Excludes the files with one of these extensions (ignoring the case), separated by comma, for example
     * excludeExt=bak,dat. A file matches when its name ends with a dot and the extension, so both excludeExt=gz and
     * excludeExt=tar.gz match mydata.tar.gz. For more flexibility use the include and exclude options.
     */
    public void setExcludeExt(String excludeExt) {
        this.excludeExt = excludeExt;
    }

    public String getPreSort() {
        return preSort;
    }

    public boolean isPreSort() {
        return preSort != null && !preSort.isBlank() && !"false".equalsIgnoreCase(preSort);
    }

    /**
     * When pre-sort is enabled then the consumer will sort the file and directory names during polling, that was
     * retrieved from the file system. You may want to do this in case you need to operate on the files in a sorted
     * order. The pre-sort is executed before the consumer starts to filter, and accept files to process by Camel. This
     * option is default=false meaning disabled. The following values are supported: name (sort by file name), modified
     * (sort by last-modified timestamp), size (sort by file size). To sort in descending (reverse) order, prefix the
     * value with a minus sign (e.g., -modified to sort newest first). The value true is an alias for name (backward
     * compatible).
     */
    public void setPreSort(String preSort) {
        this.preSort = preSort;
    }

    public boolean isDelete() {
        return delete;
    }

    /**
     * If true, the file is deleted after it is processed successfully. Cannot be combined with move.
     */
    public void setDelete(boolean delete) {
        this.delete = delete;
    }

    public boolean isFlatten() {
        return flatten;
    }

    /**
     * Whether to strip the leading paths from the file name, so only the name of the file is left. The consumer then
     * sets the CamelFileName header to the name only, and the producer strips the paths from the name it writes (from
     * the fileName option or the CamelFileName header). For example, files consumed recursively from subdirectories are
     * then all written in a single directory.
     */
    public void setFlatten(boolean flatten) {
        this.flatten = flatten;
    }

    public Expression getMove() {
        return move;
    }

    /**
     * Expression (such as Simple Language) used to dynamically set the filename when moving it after processing. To
     * move files into a .done subdirectory just enter .done.
     */
    public void setMove(Expression move) {
        this.move = move;
    }

    /**
     * Expression (such as Simple Language) used to dynamically set the filename when moving it after processing. To
     * move files into a .done subdirectory just enter .done.
     *
     * @see #setMove(org.apache.camel.Expression)
     */
    public void setMove(String fileLanguageExpression) {
        String expression = configureMoveOrPreMoveExpression(fileLanguageExpression);
        this.move = createFileLanguageExpression(expression);
    }

    public Expression getMoveFailed() {
        return moveFailed;
    }

    /**
     * Sets the move failure expression based on Simple language. For example, to move files into a .error subdirectory
     * use: .error. Note: When moving the files to the fail location Camel will handle the error and will not pick up
     * the file again.
     */
    public void setMoveFailed(Expression moveFailed) {
        this.moveFailed = moveFailed;
    }

    /**
     * Sets the move failure expression based on Simple language. For example, to move files into a .error subdirectory
     * use: .error. Note: When moving the files to the fail location Camel will handle the error and will not pick up
     * the file again.
     */
    public void setMoveFailed(String fileLanguageExpression) {
        String expression = configureMoveOrPreMoveExpression(fileLanguageExpression);
        this.moveFailed = createFileLanguageExpression(expression);
    }

    public Predicate getFilterDirectory() {
        return filterDirectory;
    }

    /**
     * A File Language predicate that filters the subdirectories to scan with recursive=true: only the directories for
     * which it is true are scanned. For example, to scan only the directory of today: ${file:onlyname} ==
     * ${date:now:yyyyMMdd}
     */
    public void setFilterDirectory(Predicate filterDirectory) {
        this.filterDirectory = filterDirectory;
    }

    /**
     * A File Language predicate that filters the subdirectories to scan with recursive=true: only the directories for
     * which it is true are scanned. For example, to scan only the directory of today: ${file:onlyname} ==
     * ${date:now:yyyyMMdd}
     */
    public void setFilterDirectory(String expression) {
        this.filterDirectory = createFileLanguagePredicate(expression);
    }

    public Predicate getFilterFile() {
        return filterFile;
    }

    /**
     * A File Language predicate that filters the files: only the files for which it is true are consumed. For example,
     * to filter on the file extension: ${file:ext} == 'txt'
     */
    public void setFilterFile(Predicate filterFile) {
        this.filterFile = filterFile;
    }

    /**
     * A File Language predicate that filters the files: only the files for which it is true are consumed. For example,
     * to filter on the file extension: ${file:ext} == 'txt'
     */
    public void setFilterFile(String expression) {
        this.filterFile = createFileLanguagePredicate(expression);
    }

    public Expression getPreMove() {
        return preMove;
    }

    /**
     * Expression (such as File Language) used to dynamically set the filename when moving it before processing. For
     * example to move in-progress files into the order directory set this value to order.
     */
    public void setPreMove(Expression preMove) {
        this.preMove = preMove;
    }

    /**
     * Expression (such as File Language) used to dynamically set the filename when moving it before processing. For
     * example to move in-progress files into the order directory set this value to order.
     */
    public void setPreMove(String fileLanguageExpression) {
        String expression = configureMoveOrPreMoveExpression(fileLanguageExpression);
        this.preMove = createFileLanguageExpression(expression);
    }

    public Expression getMoveExisting() {
        return moveExisting;
    }

    /**
     * Expression (such as File Language) used to compute file name to use when fileExist=Move is configured. To move
     * files into a backup subdirectory just enter backup. This option only supports the following File Language tokens:
     * "file:name", "file:name.ext", "file:name.noext", "file:onlyname", "file:onlyname.noext", "file:ext", and
     * "file:parent". Notice the "file:parent" is not supported by the FTP component, as the FTP component can only move
     * any existing files to a relative directory based on current dir as base.
     */
    public void setMoveExisting(Expression moveExisting) {
        this.moveExisting = moveExisting;
    }

    public FileMoveExistingStrategy getMoveExistingFileStrategy() {
        return moveExistingFileStrategy;
    }

    /**
     * A custom FileMoveExistingStrategy that moves the existing file when fileExist=Move is used. By default, the
     * component uses its own implementation, which moves the file to the name computed by moveExisting.
     */
    public void setMoveExistingFileStrategy(FileMoveExistingStrategy moveExistingFileStrategy) {
        this.moveExistingFileStrategy = moveExistingFileStrategy;
    }

    /**
     * Expression (such as File Language) used to compute file name to use when fileExist=Move is configured. To move
     * files into a backup subdirectory just enter backup. This option only supports the following File Language tokens:
     * "file:name", "file:name.ext", "file:name.noext", "file:onlyname", "file:onlyname.noext", "file:ext", and
     * "file:parent". Notice the "file:parent" is not supported by the FTP component, as the FTP component can only move
     * any existing files to a relative directory based on current dir as base.
     */
    public void setMoveExisting(String fileLanguageExpression) {
        String expression = configureMoveOrPreMoveExpression(fileLanguageExpression);
        this.moveExisting = createFileLanguageExpression(expression);
    }

    public Expression getFileName() {
        return fileName;
    }

    /**
     * The file name, as an expression such as the File Language. Consumer: only the file with exactly this name is
     * consumed, as the name is not a pattern (use antInclude or include to consume the files that match a pattern); for
     * example consume the file of today with mydata-${date:now:yyyyMMdd}.txt. Producer: the name of the file to write;
     * when set, it is used instead of the CamelFileName header, unless that header holds an org.apache.camel.Expression
     * (a String header is used as it is, not evaluated). A String value of this option is evaluated with the File
     * Language, and an Expression object as it is. The producer also supports the CamelOverruleFileName header, which
     * takes precedence over the CamelFileName header and is used only once, so CamelFileName does not have to be stored
     * and restored around the producer.
     */
    public void setFileName(Expression fileName) {
        this.fileName = fileName;
        this.staticFileName = null;
        // what an expression object reads is unknown, so poll and pollEnrich evaluate it for each file found as before
        this.fileNameUsesFileFunctions = true;
    }

    /**
     * The file name, as an expression such as the File Language. Consumer: only the file with exactly this name is
     * consumed, as the name is not a pattern (use antInclude or include to consume the files that match a pattern); for
     * example consume the file of today with mydata-${date:now:yyyyMMdd}.txt. Producer: the name of the file to write;
     * when set, it is used instead of the CamelFileName header, unless that header holds an org.apache.camel.Expression
     * (a String header is used as it is, not evaluated). A String value of this option is evaluated with the File
     * Language, and an Expression object as it is. The producer also supports the CamelOverruleFileName header, which
     * takes precedence over the CamelFileName header and is used only once, so CamelFileName does not have to be stored
     * and restored around the producer.
     */
    public void setFileName(String fileLanguageExpression) {
        this.fileName = createFileLanguageExpression(fileLanguageExpression);
        // a name without $ is a constant (see createFileLanguageExpression)
        this.staticFileName = fileLanguageExpression != null && !fileLanguageExpression.contains("$")
                ? fileLanguageExpression : null;
        this.fileNameUsesFileFunctions
                = fileLanguageExpression != null && FILE_FUNCTION.matcher(fileLanguageExpression).find();
    }

    /**
     * Whether the fileName uses the file functions of the File Language, such as ${file:name}, which read the file
     * found. Poll and pollEnrich evaluate such a fileName for each file found, and any other on the message they enrich
     * (CAMEL-25792).
     */
    boolean isFileNameUsingFileFunctions() {
        return fileNameUsesFileFunctions;
    }

    public String getDoneFileName() {
        return doneFileName;
    }

    /**
     * The name of the done file, an empty file that marks a file as complete. Producer: after the file is written, the
     * done file is written in the same directory. Consumer: a file is only consumed when its done file exists in the
     * same directory, and the done file is deleted once the file is consumed (unless noop=true). The name is either a
     * fixed name, or uses the placeholders ${file:name} and ${file:name.noext}, which are the only ones supported; the
     * consumer supports the fixed part of the name either as a prefix or as a suffix, not both.
     */
    public void setDoneFileName(String doneFileName) {
        this.doneFileName = doneFileName;
    }

    @Override
    public int getBrowseLimit() {
        return browseLimit;
    }

    /**
     * Maximum number of messages to keep in memory available for browsing. Use 0 for unlimited.
     */
    @Override
    public void setBrowseLimit(int browseLimit) {
        this.browseLimit = browseLimit;
    }

    public Boolean isIdempotent() {
        return idempotent != null ? idempotent : false;
    }

    public boolean isIdempotentEager() {
        // an idempotent read lock adds the key to the same idempotent repository when it acquires the lock, so the
        // consumer only checks the repository: adding the key eagerly would make the read lock refuse every file
        if (isIdempotentReadLock()) {
            return false;
        }
        return idempotentEager != null ? idempotentEager : false;
    }

    private boolean isIdempotentReadLock() {
        // the readLock option is not used with a custom process strategy or exclusive read lock strategy
        return processStrategy == null && exclusiveReadLockStrategy == null && isIdempotentReadLockName(readLock);
    }

    private static boolean isIdempotentReadLockName(String readLock) {
        return readLock != null && IDEMPOTENT_READ_LOCKS.contains(readLock);
    }

    /**
     * Logs a WARN when the idempotentRepository or idempotentKey option is set but the consumer does not use it: the
     * consumer uses them only with idempotent=true (noop=true turns it on), and the idempotent read locks use them as
     * well. A custom process strategy or read lock may use them, so there is no WARN then. Call it after noop=true has
     * turned on idempotent.
     */
    protected void warnIfIdempotentOptionsUnused() {
        if (idempotent != null || processStrategy != null || exclusiveReadLockStrategy != null
                || isIdempotentReadLockName(readLock)) {
            return;
        }
        String options;
        if (idempotentRepository != null && idempotentKey != null) {
            options = "the idempotentRepository and idempotentKey options";
        } else if (idempotentRepository != null) {
            options = "the idempotentRepository option";
        } else if (idempotentKey != null) {
            options = "the idempotentKey option";
        } else {
            return;
        }
        LOG.warn("The consumer of {} does not use {}, as idempotent=true is not set: files already consumed are not skipped."
                 + " Set idempotent=true to skip them.",
                this, options);
    }

    /**
     * Logs a WARN for consumer options that start but do not do what they say:
     * <ul>
     * <li>noop=true with delete=true: delete wins, and the consumer deletes the files.</li>
     * <li>noop=true with move: noop wins, and the consumer does not move the files.</li>
     * <li>a fixed fileName with the wildcards * or ?: the name is compared as is, so it matches no file but one with
     * this exact name.</li>
     * </ul>
     * A custom process strategy decides itself what happens to the files, so there is no WARN for noop then.
     */
    protected void warnIfConsumerOptionsConflict() {
        if (noop && processStrategy == null) {
            if (delete) {
                LOG.warn("The consumer of {} has both noop=true and delete=true: delete wins, and the files are deleted"
                         + " after they are processed. Remove delete=true to leave the files in place, or noop=true to"
                         + " delete them.",
                        this);
            }
            if (move != null) {
                LOG.warn("The consumer of {} has both noop=true and the move option: noop wins, and the files are not moved"
                         + " after they are processed. Remove noop=true to move the files, or the move option to leave them"
                         + " in place.",
                        this);
            }
        }
        if (staticFileName != null && (staticFileName.indexOf('*') >= 0 || staticFileName.indexOf('?') >= 0)) {
            LOG.warn("The consumer of {} only consumes a file named exactly {}: the fileName option is a file name, not a"
                     + " pattern. To consume the files that match {} use antInclude={} (or include with a regular"
                     + " expression) instead of fileName.",
                    this, staticFileName, staticFileName, staticFileName);
        }
    }

    public String getCharset() {
        return charset;
    }

    /**
     * The charset (encoding) of the file content, such as UTF-8. The consumer uses it when the file content is read as
     * text, and the producer writes text with this charset. When writing, Camel may have to read the whole message into
     * memory to convert it to the charset, so do not use it with big messages. Use it only for text files: the producer
     * reads the body as text and encodes it with the charset, which corrupts a binary file such as an image, a zip or a
     * PDF file.
     */
    public void setCharset(String charset) {
        IOHelper.validateCharset(charset);
        this.charset = charset;
    }

    protected boolean isIdempotentSet() {
        return idempotent != null;
    }

    public Boolean getIdempotent() {
        return idempotent;
    }

    /**
     * Option to use the Idempotent Consumer EIP pattern to let Camel skip already processed files. Will by default use
     * a memory based LRUCache that holds 1000 entries. If noop=true then idempotent will be enabled as well to avoid
     * consuming the same files over and over again. Setting only idempotentRepository or idempotentKey does not turn it
     * on.
     */
    public void setIdempotent(Boolean idempotent) {
        this.idempotent = idempotent;
    }

    public Boolean getIdempotentEager() {
        return idempotentEager;
    }

    /**
     * Sets whether to eagerly add the filename to the idempotent repository or wait until the exchange is complete.
     * Does not apply with an idempotent read lock (readLock=idempotent, idempotent-changed or idempotent-rename), which
     * adds the filename when it acquires the lock.
     */
    public void setIdempotentEager(Boolean idempotentEager) {
        this.idempotentEager = idempotentEager;
    }

    public Expression getIdempotentKey() {
        return idempotentKey;
    }

    /**
     * To use a custom idempotent key. By default the absolute path of the file is used. You can use the File Language,
     * for example to use the file name and file size, you can do: idempotentKey=${file:name}-${file:size}. It is used
     * only with idempotent=true (noop=true turns it on), or by an idempotent read lock (readLock=idempotent,
     * idempotent-changed or idempotent-rename) of the file component.
     */
    public void setIdempotentKey(Expression idempotentKey) {
        this.idempotentKey = idempotentKey;
    }

    /**
     * To use a custom idempotent key. By default the absolute path of the file is used. You can use the File Language,
     * for example to use the file name and file size, you can do: idempotentKey=${file:name}-${file:size}. It is used
     * only with idempotent=true (noop=true turns it on), or by an idempotent read lock (readLock=idempotent,
     * idempotent-changed or idempotent-rename) of the file component.
     */
    public void setIdempotentKey(String expression) {
        this.idempotentKey = createFileLanguageExpression(expression);
    }

    public IdempotentRepository getIdempotentRepository() {
        return idempotentRepository;
    }

    /**
     * A pluggable repository org.apache.camel.spi.IdempotentRepository which by default use MemoryIdempotentRepository
     * if none is specified and idempotent is true. It is used only with idempotent=true (noop=true turns it on), or by
     * an idempotent read lock (readLock=idempotent, idempotent-changed or idempotent-rename) of the file component. Set
     * without them, it does not skip any file.
     */
    public void setIdempotentRepository(IdempotentRepository idempotentRepository) {
        this.idempotentRepository = idempotentRepository;
    }

    public GenericFileFilter<T> getFilter() {
        return filter;
    }

    /**
     * Pluggable filter as a org.apache.camel.component.file.GenericFileFilter class. Will skip files if filter returns
     * false in its accept() method.
     */
    public void setFilter(GenericFileFilter<T> filter) {
        this.filter = filter;
    }

    public Comparator<GenericFile<T>> getSorter() {
        return sorter;
    }

    /**
     * Pluggable sorter as a java.util.Comparator class that compares org.apache.camel.component.file.GenericFile
     * objects.
     */
    public void setSorter(Comparator<GenericFile<T>> sorter) {
        this.sorter = sorter;
    }

    public Comparator<Exchange> getSortBy() {
        return sortBy;
    }

    /**
     * Sorts the files with File Language expressions, such as sortBy=file:name. Separate several groups with a
     * semicolon to sort by the next group when the previous one is equal, such as sortBy=file:modified;file:name.
     * Prefix a group with reverse: to sort it in reverse order, and with ignoreCase: to compare text ignoring the case
     * (reverse: comes first when both are used).
     */
    public void setSortBy(Comparator<Exchange> sortBy) {
        this.sortBy = sortBy;
    }

    /**
     * Sorts the files with File Language expressions, such as sortBy=file:name. Separate several groups with a
     * semicolon to sort by the next group when the previous one is equal, such as sortBy=file:modified;file:name.
     * Prefix a group with reverse: to sort it in reverse order, and with ignoreCase: to compare text ignoring the case
     * (reverse: comes first when both are used).
     */
    public void setSortBy(String expression) {
        setSortBy(expression, false);
    }

    public void setSortBy(String expression, boolean reverse) {
        setSortBy(GenericFileDefaultSorter.sortByFileLanguage(getCamelContext(), expression, reverse));
    }

    public boolean isShuffle() {
        return shuffle;
    }

    /**
     * To shuffle the list of files (sort in random order)
     */
    public void setShuffle(boolean shuffle) {
        this.shuffle = shuffle;
    }

    public String getTempPrefix() {
        return tempPrefix;
    }

    /**
     * This option is used to write the file using a temporary name and then, after the write is complete, rename it to
     * the real name. Can be used to identify files being written and also avoid consumers (not using exclusive read
     * locks) reading in progress files. Is often used by FTP when uploading big files.
     */
    public void setTempPrefix(String tempPrefix) {
        this.tempPrefix = tempPrefix;
        // use only name as we set a prefix in from on the name
        setTempFileName(tempPrefix + "${file:onlyname}");
    }

    public Expression getTempFileName() {
        return tempFileName;
    }

    /**
     * The same as tempPrefix option but offering a more fine grained control on the naming of the temporary filename as
     * it uses the File Language. The location for tempFilename is relative to the final file location in the option
     * 'fileName', not the target directory in the base uri. For example if option fileName includes a directory prefix:
     * dir/finalFilename then tempFileName is relative to that subdirectory dir.
     */
    public void setTempFileName(Expression tempFileName) {
        this.tempFileName = tempFileName;
    }

    /**
     * The same as tempPrefix option but offering a more fine grained control on the naming of the temporary filename as
     * it uses the File Language. The location for tempFilename is relative to the final file location in the option
     * 'fileName', not the target directory in the base uri. For example if option fileName includes a directory prefix:
     * dir/finalFilename then tempFileName is relative to that subdirectory dir.
     */
    public void setTempFileName(String tempFileNameExpression) {
        this.tempFileName = createFileLanguageExpression(tempFileNameExpression);
    }

    public boolean isEagerDeleteTargetFile() {
        return eagerDeleteTargetFile;
    }

    /**
     * Whether to delete an existing target file before the temporary file is written, when fileExist=Override is used
     * with tempFileName or tempPrefix. Set it to false to keep the existing target file while the temporary file is
     * written, for example when writing big files: the target file is then deleted just before the temporary file is
     * renamed to it. With fileExist=Move, it also controls what happens when a file already exists at the name given by
     * moveExisting: true deletes that file before the move, false fails the move with an exception.
     */
    public void setEagerDeleteTargetFile(boolean eagerDeleteTargetFile) {
        this.eagerDeleteTargetFile = eagerDeleteTargetFile;
    }

    public GenericFileConfiguration getConfiguration() {
        if (configuration == null) {
            configuration = new GenericFileConfiguration();
        }
        return configuration;
    }

    public void setConfiguration(GenericFileConfiguration configuration) {
        this.configuration = configuration;
    }

    public GenericFileExclusiveReadLockStrategy<T> getExclusiveReadLockStrategy() {
        return exclusiveReadLockStrategy;
    }

    /**
     * A custom org.apache.camel.component.file.GenericFileExclusiveReadLockStrategy to use as the read lock. When set,
     * the readLock option is not used.
     */
    public void setExclusiveReadLockStrategy(GenericFileExclusiveReadLockStrategy<T> exclusiveReadLockStrategy) {
        this.exclusiveReadLockStrategy = exclusiveReadLockStrategy;
    }

    public String getReadLock() {
        return readLock;
    }

    /**
     * Used by the consumer to only pick up a file that is not in progress (being written), by first getting an
     * exclusive read lock on it. The consumer waits until the lock is granted (see readLockTimeout). The supported read
     * locks are:&lt;p&gt; - none - No read lock is used.&lt;p&gt; - markerFile - Camel creates a marker file (the file
     * name with the .camelLock extension), and does not pick up a file that already has one.&lt;p&gt; - changed - Uses
     * the file length and modification timestamp to detect whether the file is still being written. It takes at least
     * readLockCheckInterval to decide, so it cannot consume files as fast as the others, but it can be more reliable,
     * as the JDK IO API cannot always detect whether another process is using a file.&lt;p&gt; - fileLock - Uses
     * java.nio.channels.FileLock. Not supported on Windows. Avoid it on a remote file system mounted as a share, unless
     * that file system supports distributed file locks.&lt;p&gt; - rename - Tries to rename the file, to test whether
     * it can get an exclusive read lock.&lt;p&gt; - idempotent - Uses the idempotentRepository as the read lock. This
     * supports clustering if the idempotent repository implementation does.&lt;p&gt; - idempotent-changed - Combines
     * the idempotentRepository and changed as the read lock. This supports clustering if the idempotent repository
     * implementation does.&lt;p&gt; - idempotent-rename - Combines the idempotentRepository and rename as the read
     * lock. This supports clustering if the idempotent repository implementation does.&lt;p&gt; Not all read locks suit
     * a cluster, where consumers on several nodes compete for the same files on a shared file system. markerFile
     * creates the marker file with a close to atomic operation, but this is not guaranteed to work in a cluster.
     * fileLock may work better, but the file system must support distributed file locks. The idempotent read locks
     * support clustering if the idempotent repository does, such as the ones of the Hazelcast or Infinispan components.
     */
    public void setReadLock(String readLock) {
        this.readLock = readLock;
    }

    public long getReadLockCheckInterval() {
        return readLockCheckInterval;
    }

    /**
     * The interval in millis between the attempts to acquire the read lock, for the read locks that retry (changed,
     * fileLock and rename, and also idempotent-changed and idempotent-rename of the file component). For example, set a
     * higher interval with readLock=changed to cater for slow writes. readLockTimeout must be higher than
     * readLockCheckInterval; as a rule of thumb, make the timeout at least 2 or 3 times the interval, so the read lock
     * has enough time to be acquired before the timeout.
     */
    public void setReadLockCheckInterval(long readLockCheckInterval) {
        this.readLockCheckInterval = readLockCheckInterval;
    }

    public long getReadLockTimeout() {
        return readLockTimeout;
    }

    /**
     * The timeout in millis to acquire the read lock. When the lock is not granted within the timeout, the file is
     * skipped and tried again on the next poll. 0 or lower waits forever. Used by the changed, fileLock and rename read
     * locks (and also idempotent-changed and idempotent-rename of the file component). readLockTimeout must be higher
     * than readLockCheckInterval; as a rule of thumb, make the timeout at least 2 or 3 times the interval, so the read
     * lock has enough time to be acquired before the timeout.
     */
    public void setReadLockTimeout(long readLockTimeout) {
        this.readLockTimeout = readLockTimeout;
    }

    public boolean isReadLockMarkerFile() {
        return readLockMarkerFile;
    }

    /**
     * Whether the changed, fileLock and rename read locks also create a marker file, to keep other processes from
     * picking up the same files. Set it to false, for example, to not write marker files to the file system. Only used
     * by the file component.
     */
    public void setReadLockMarkerFile(boolean readLockMarkerFile) {
        this.readLockMarkerFile = readLockMarkerFile;
    }

    public boolean isReadLockDeleteOrphanLockFiles() {
        return readLockDeleteOrphanLockFiles;
    }

    /**
     * Whether to delete, when the consumer starts, the marker files (.camelLock) left in the directory, for example
     * after the JVM crashed. Used by the markerFile, changed and fileLock read locks; the fileLock read lock only does
     * this when readLockMarkerFile is true. If false, a file with an orphaned marker file is not picked up; such a
     * marker file may also belong to another node that reads the same shared directory.
     */
    public void setReadLockDeleteOrphanLockFiles(boolean readLockDeleteOrphanLockFiles) {
        this.readLockDeleteOrphanLockFiles = readLockDeleteOrphanLockFiles;
    }

    public LoggingLevel getReadLockLoggingLevel() {
        return readLockLoggingLevel;
    }

    /**
     * The logging level of the message logged when a read lock cannot be acquired, for example OFF for no logging. Used
     * by the read locks changed, fileLock, idempotent, idempotent-changed, idempotent-rename and rename.
     */
    public void setReadLockLoggingLevel(LoggingLevel readLockLoggingLevel) {
        this.readLockLoggingLevel = readLockLoggingLevel;
    }

    public long getReadLockMinLength() {
        return readLockMinLength;
    }

    /**
     * The minimum length in bytes a file must have before the changed read lock (readLock=changed or
     * idempotent-changed) acquires it. The default 1 means an empty file is not consumed; set 0 to consume empty files.
     */
    public void setReadLockMinLength(long readLockMinLength) {
        this.readLockMinLength = readLockMinLength;
    }

    public long getReadLockMinAge() {
        return readLockMinAge;
    }

    /**
     * The minimum age in millis a file must have before the changed read lock (readLock=changed or idempotent-changed)
     * acquires it, for example readLockMinAge=300s for 5 minutes. When set, the read lock acquires a file as soon as it
     * is older than this, without waiting for its length and timestamp to stay the same, which can make it faster.
     */
    public void setReadLockMinAge(long readLockMinAge) {
        this.readLockMinAge = readLockMinAge;
    }

    public boolean isReadLockRemoveOnRollback() {
        return readLockRemoveOnRollback;
    }

    /**
     * Used by the idempotent read locks (readLock=idempotent, idempotent-changed or idempotent-rename): whether to
     * remove the key of the file from the idempotent repository when processing the file failed (rollback), so the file
     * can be picked up again. If false, the key is confirmed instead, as on a commit. When a stop of the route cuts off
     * the processing of the file, the key is always removed, unless preMove is used.
     */
    public void setReadLockRemoveOnRollback(boolean readLockRemoveOnRollback) {
        this.readLockRemoveOnRollback = readLockRemoveOnRollback;
    }

    public boolean isReadLockRemoveOnCommit() {
        return readLockRemoveOnCommit;
    }

    /**
     * Used by the idempotent read locks (readLock=idempotent, idempotent-changed or idempotent-rename): whether to
     * remove the key of the file from the idempotent repository when the file was processed successfully (commit). By
     * default the key is kept (confirmed), so another active node does not pick up the file due to a race condition;
     * the idempotent repository can evict the key later, if it supports eviction. See also
     * readLockIdempotentReleaseDelay.
     */
    public void setReadLockRemoveOnCommit(boolean readLockRemoveOnCommit) {
        this.readLockRemoveOnCommit = readLockRemoveOnCommit;
    }

    public int getReadLockIdempotentReleaseDelay() {
        return readLockIdempotentReleaseDelay;
    }

    /**
     * The delay in millis before the read lock of readLock=idempotent or idempotent-changed is released, that is,
     * before the key of the file is removed from or confirmed in the idempotent repository on commit or rollback. In an
     * active/active cluster with a shared idempotent repository, the delay widens the time in which the file counts as
     * locked, so other nodes do not pick up the same file due to a race condition; this matters when the key is
     * removed, as with readLockRemoveOnCommit=true. The delay blocks the thread, unless readLockIdempotentReleaseAsync
     * is true or readLockIdempotentReleaseExecutorService is set. 0 (the default) means no delay.
     */
    public void setReadLockIdempotentReleaseDelay(int readLockIdempotentReleaseDelay) {
        this.readLockIdempotentReleaseDelay = readLockIdempotentReleaseDelay;
    }

    public boolean isReadLockIdempotentReleaseAsync() {
        return readLockIdempotentReleaseAsync;
    }

    /**
     * Whether the delayed release of readLockIdempotentReleaseDelay runs asynchronously on a scheduled thread pool,
     * instead of blocking the thread for the delay.
     */
    public void setReadLockIdempotentReleaseAsync(boolean readLockIdempotentReleaseAsync) {
        this.readLockIdempotentReleaseAsync = readLockIdempotentReleaseAsync;
    }

    public int getReadLockIdempotentReleaseAsyncPoolSize() {
        return readLockIdempotentReleaseAsyncPoolSize;
    }

    /**
     * The number of core threads of the scheduled thread pool that runs the delayed release tasks with
     * readLockIdempotentReleaseAsync=true. Not used when readLockIdempotentReleaseExecutorService is set. Only raise it
     * when updating the idempotent repository is slow, or there are a lot of files to process.
     */
    public void setReadLockIdempotentReleaseAsyncPoolSize(int readLockIdempotentReleaseAsyncPoolSize) {
        this.readLockIdempotentReleaseAsyncPoolSize = readLockIdempotentReleaseAsyncPoolSize;
    }

    public ScheduledExecutorService getReadLockIdempotentReleaseExecutorService() {
        return readLockIdempotentReleaseExecutorService;
    }

    /**
     * A custom (for example shared) scheduled thread pool that runs the delayed release tasks of
     * readLockIdempotentReleaseDelay; setting it makes the release asynchronous.
     */
    public void setReadLockIdempotentReleaseExecutorService(ScheduledExecutorService readLockIdempotentReleaseExecutorService) {
        this.readLockIdempotentReleaseExecutorService = readLockIdempotentReleaseExecutorService;
    }

    public int getBufferSize() {
        return bufferSize;
    }

    /**
     * Buffer size in bytes used for writing files (or in case of FTP for downloading and uploading files).
     */
    public void setBufferSize(int bufferSize) {
        if (bufferSize <= 0) {
            throw new IllegalArgumentException("BufferSize must be a positive value, was " + bufferSize);
        }
        this.bufferSize = bufferSize;
    }

    public GenericFileExist getFileExist() {
        return fileExist;
    }

    /**
     * What to do when a file with the same name already exists:&lt;p&gt; - Override - replaces the existing file (the
     * default).&lt;p&gt; - Append - adds the content to the existing file.&lt;p&gt; - Fail - fails with a
     * GenericFileOperationFailedException.&lt;p&gt; - Ignore - keeps the existing file and writes nothing, without
     * failing.&lt;p&gt; - Move - moves the existing file to the name given by the moveExisting option (which must be
     * set) before writing the file. The eagerDeleteTargetFile option controls what happens when a file already exists
     * at that name.&lt;p&gt; - TryRename - only used with tempFileName or tempPrefix: renames the temporary file to the
     * real name without checking whether a file exists, which can be faster on some file systems and FTP servers.
     */
    public void setFileExist(GenericFileExist fileExist) {
        this.fileExist = fileExist;
    }

    public boolean isAutoCreate() {
        return autoCreate;
    }

    /**
     * Automatically create missing directories in the file's pathname. For the file consumer, that means creating the
     * starting directory. For the file producer, it means the directory the files should be written to.
     */
    public void setAutoCreate(boolean autoCreate) {
        this.autoCreate = autoCreate;
    }

    public GenericFileProcessStrategy<T> getProcessStrategy() {
        return processStrategy;
    }

    /**
     * A pluggable org.apache.camel.component.file.GenericFileProcessStrategy allowing you to implement your own
     * readLock option or similar. Can also be used when special conditions must be met before a file can be consumed,
     * such as a special ready file exists. If this option is set then the readLock option does not apply.
     */
    public void setProcessStrategy(GenericFileProcessStrategy<T> processStrategy) {
        this.processStrategy = processStrategy;
    }

    public String getLocalWorkDirectory() {
        return localWorkDirectory;
    }

    /**
     * A local directory to download the remote files into, so their content is stored in local files instead of in
     * memory. Useful to save memory when consuming very big files. Not used by the file component.
     */
    public void setLocalWorkDirectory(String localWorkDirectory) {
        this.localWorkDirectory = localWorkDirectory;
    }

    public int getMaxMessagesPerPoll() {
        return maxMessagesPerPoll;
    }

    /**
     * The maximum number of files to consume in one poll. 0 or negative (the default) means no limit. Can be used, for
     * example, to avoid picking up thousands of files at once when the server starts. With eagerMaxMessagesPerPoll=true
     * (the default) the limit applies while the files are scanned, before any sorting: with 100000 files and
     * maxMessagesPerPoll=500, the first 500 files found are taken and then sorted. Set eagerMaxMessagesPerPoll=false to
     * scan and sort all the files first, and then take the limit.
     */
    public void setMaxMessagesPerPoll(int maxMessagesPerPoll) {
        this.maxMessagesPerPoll = maxMessagesPerPoll;
    }

    public boolean isEagerMaxMessagesPerPoll() {
        return eagerMaxMessagesPerPoll;
    }

    /**
     * Allows for controlling whether the limit from maxMessagesPerPoll is eager or not. If eager then the limit is
     * during the scanning of files, and the file, sftp, mina-sftp and smb consumers stop reading the directory once the
     * limit is hit, unless preSort or doneFileName is used, as they need the whole directory. Where as false would scan
     * all files, and then perform sorting. Setting this option to false allows for sorting all files first, and then
     * limit the poll. Mind that this requires a higher memory usage as all file details are in memory to perform the
     * sorting.
     */
    public void setEagerMaxMessagesPerPoll(boolean eagerMaxMessagesPerPoll) {
        this.eagerMaxMessagesPerPoll = eagerMaxMessagesPerPoll;
    }

    public int getMaxDepth() {
        return maxDepth;
    }

    /**
     * The maximum depth to traverse when recursively processing a directory. maxDepth=1 means only the starting
     * directory.
     */
    public void setMaxDepth(int maxDepth) {
        this.maxDepth = maxDepth;
    }

    public int getMinDepth() {
        return minDepth;
    }

    /**
     * The minimum depth to start processing when recursively processing a directory. Using minDepth=1 means the base
     * directory. Using minDepth=2 means the first sub directory.
     */
    public void setMinDepth(int minDepth) {
        this.minDepth = minDepth;
    }

    public IdempotentRepository getInProgressRepository() {
        return inProgressRepository;
    }

    /**
     * A custom org.apache.camel.spi.IdempotentRepository that keeps track of the files being consumed, so that a later
     * poll does not pick up a file that is still in progress. By default, a memory based repository (of up to 50000
     * entries) is used.
     */
    public void setInProgressRepository(IdempotentRepository inProgressRepository) {
        this.inProgressRepository = inProgressRepository;
    }

    public boolean isKeepLastModified() {
        return keepLastModified;
    }

    /**
     * Whether to set the last modified timestamp of the written file to the value of the CamelFileLastModified header
     * (a java.util.Date or a long), for example to keep the timestamp of the source file. Nothing is set when the
     * header is missing. Only used by the file component.
     */
    public void setKeepLastModified(boolean keepLastModified) {
        this.keepLastModified = keepLastModified;
    }

    public boolean isAllowNullBody() {
        return allowNullBody;
    }

    /**
     * Whether a message with a null body can be written. If true, an empty file is written: an existing file is
     * truncated with fileExist=Override, and left unchanged with fileExist=Append. If false, a null body fails with a
     * GenericFileOperationFailedException.
     */
    public void setAllowNullBody(boolean allowNullBody) {
        this.allowNullBody = allowNullBody;
    }

    public boolean isJailStartingDirectory() {
        return jailStartingDirectory;
    }

    /**
     * Used for jailing (restricting) writing files to the starting directory (and sub) only. This is enabled by default
     * to not allow Camel to write files to outside directories (to be more secured out of the box). You can turn this
     * off to allow writing files to directories outside the starting directory, such as parent or root folders. For
     * consumers that use a localWorkDirectory, this also restricts the downloaded files to stay within the configured
     * localWorkDirectory.
     */
    public void setJailStartingDirectory(boolean jailStartingDirectory) {
        this.jailStartingDirectory = jailStartingDirectory;
    }

    public String getAppendChars() {
        return appendChars;
    }

    /**
     * Characters (text) to write after the content of each message, such as a new line or another separator between the
     * messages. Only used with fileExist=Append. For a new line, carriage return or tab, use \n, \r or \t (a backslash
     * and the letter).
     */
    public void setAppendChars(String appendChars) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < appendChars.length(); i++) {
            char ch = appendChars.charAt(i);
            boolean escaped = '\\' == ch;
            if (escaped && i < appendChars.length() - 1) {
                // grab next character to escape
                char next = appendChars.charAt(i + 1);
                // special for new line, tabs and carriage return
                if ('n' == next) {
                    sb.append("\n");
                    i++;
                    continue;
                } else if ('t' == next) {
                    sb.append("\t");
                    i++;
                    continue;
                } else if ('r' == next) {
                    sb.append("\r");
                    i++;
                    continue;
                }
            }
            // not special just a regular character
            sb.append(ch);
        }
        this.appendChars = sb.toString();
    }

    public ExceptionHandler getOnCompletionExceptionHandler() {
        return onCompletionExceptionHandler;
    }

    /**
     * A custom org.apache.camel.spi.ExceptionHandler that handles the exceptions thrown when the consumer completes a
     * file, by a commit or a rollback (such as moving or deleting the file). By default, the exceptions are logged at
     * WARN level and ignored.
     */
    public void setOnCompletionExceptionHandler(ExceptionHandler onCompletionExceptionHandler) {
        this.onCompletionExceptionHandler = onCompletionExceptionHandler;
    }

    public boolean isSynchronous() {
        return synchronous;
    }

    /**
     * Whether the consumer routes each file synchronously, so the poll waits until the route has finished with the
     * file. By default, the consumer uses the asynchronous routing engine: when the route continues on another thread,
     * the poll goes on with the next file.
     */
    public void setSynchronous(boolean synchronous) {
        this.synchronous = synchronous;
    }

    public String getChecksumFileAlgorithm() {
        return checksumFileAlgorithm;
    }

    /**
     * The algorithm of a checksum to calculate from the content of the written file. The checksum is set in the
     * CamelFileChecksum header (and written to a checksum file, see checksumWriteFile). The name is passed to
     * java.security.MessageDigest, which accepts names such as MD5, SHA-1, SHA-256 or SHA3-256.
     */
    public void setChecksumFileAlgorithm(String checksumFileAlgorithm) {
        this.checksumFileAlgorithm = checksumFileAlgorithm;
    }

    public boolean isChecksumWriteFile() {
        return checksumWriteFile;
    }

    /**
     * Whether to also write the checksum to a file, when checksumFileAlgorithm is set. The checksum file is written in
     * the same directory as the file, with the algorithm as extension (for example hello.txt.MD5 with
     * checksumFileAlgorithm=MD5).
     */
    public void setChecksumWriteFile(boolean checksumWriteFile) {
        this.checksumWriteFile = checksumWriteFile;
    }

    /**
     * Configures the given message with the file which sets the body to the file object.
     */
    public void configureMessage(GenericFile<T> file, Message message) {
        message.setBody(file);

        if (flatten) {
            // when flatten the file name should not contain any paths
            message.setHeader(FileConstants.FILE_NAME, file.getFileNameOnly());
        } else {
            // compute name to set on header that should be relative to starting
            // directory
            String name = file.isAbsolute() ? file.getAbsoluteFilePath() : file.getRelativeFilePath();

            // skip leading endpoint configured directory
            String endpointPath = getConfiguration().getDirectory() + getFileSeparator();

            // need to normalize paths to ensure we can match using startsWith
            endpointPath = FileUtil.normalizePath(endpointPath);
            String copyOfName = FileUtil.normalizePath(name);
            if (ObjectHelper.isNotEmpty(endpointPath) && copyOfName.startsWith(endpointPath)) {
                name = name.substring(endpointPath.length());
            }

            // adjust filename
            message.setHeader(FileConstants.FILE_NAME, name);
        }
    }

    /**
     * Set up the exchange properties with the options of the file endpoint
     */
    @Override
    public void configureExchange(Exchange exchange) {
        // Now we just set the charset property here
        if (getCharset() != null) {
            exchange.setProperty(ExchangePropertyKey.CHARSET_NAME, getCharset());
        }
    }

    /**
     * Strategy to configure the move, preMove, or moveExisting option based on a String input.
     *
     * @param  expression the original string input
     * @return            configured string or the original if no modifications is needed
     */
    protected String configureMoveOrPreMoveExpression(String expression) {
        // if the expression already have ${ } placeholders then pass it
        // unmodified
        if (isSimpleLanguage(expression)) {
            return expression;
        }

        // remove trailing slash
        expression = FileUtil.stripTrailingSeparator(expression);

        StringBuilder sb = new StringBuilder(64);

        // if relative then insert start with the parent folder
        if (!isAbsolute(expression)) {
            sb.append("${file:parent}");
            sb.append(getFileSeparator());
        }
        // insert the directory the end user provided
        sb.append(expression);
        // append only the filename (file:name can contain a relative path, so
        // we must use onlyname)
        sb.append(getFileSeparator());
        sb.append("${file:onlyname}");

        return sb.toString();
    }

    protected Map<String, Object> getParamsAsMap() {
        Map<String, Object> params = new HashMap<>();

        if (isNoop()) {
            params.put("noop", Boolean.toString(true));
        }
        if (isDelete()) {
            params.put("delete", Boolean.toString(true));
        }
        if (move != null) {
            params.put("move", move);
        }
        if (moveFailed != null) {
            params.put("moveFailed", moveFailed);
        }
        if (preMove != null) {
            params.put("preMove", preMove);
        }
        if (exclusiveReadLockStrategy != null) {
            params.put("exclusiveReadLockStrategy", exclusiveReadLockStrategy);
        }
        if (readLock != null) {
            params.put("readLock", readLock);
        }
        if (isIdempotentReadLockName(readLock)) {
            params.put("readLockIdempotentRepository", idempotentRepository);
        }
        if (readLockCheckInterval > 0) {
            params.put("readLockCheckInterval", readLockCheckInterval);
        }
        if (readLockTimeout > 0) {
            params.put("readLockTimeout", readLockTimeout);
        }
        params.put("readLockMarkerFile", readLockMarkerFile);
        params.put("readLockDeleteOrphanLockFiles", readLockDeleteOrphanLockFiles);
        params.put("readLockMinLength", readLockMinLength);
        params.put("readLockLoggingLevel", readLockLoggingLevel);
        params.put("readLockMinAge", readLockMinAge);
        params.put("readLockRemoveOnRollback", readLockRemoveOnRollback);
        params.put("readLockRemoveOnCommit", readLockRemoveOnCommit);
        if (readLockIdempotentReleaseDelay > 0) {
            params.put("readLockIdempotentReleaseDelay", readLockIdempotentReleaseDelay);
        }
        params.put("readLockIdempotentReleaseAsync", readLockIdempotentReleaseAsync);
        if (readLockIdempotentReleaseAsyncPoolSize > 0) {
            params.put("readLockIdempotentReleaseAsyncPoolSize", readLockIdempotentReleaseAsyncPoolSize);
        }
        if (readLockIdempotentReleaseExecutorService != null) {
            params.put("readLockIdempotentReleaseExecutorService", readLockIdempotentReleaseExecutorService);
        }
        if (checksumFileAlgorithm != null) {
            params.put("checksumFileAlgorithm", checksumFileAlgorithm);
        }
        return params;
    }

    private Expression createFileLanguageExpression(String expression) {
        Language language;
        // only use file language if the name is complex (eg. using $)
        if (expression.contains("$")) {
            language = getCamelContext().resolveLanguage("file");
        } else {
            language = getCamelContext().resolveLanguage("constant");
        }
        return language.createExpression(expression);
    }

    private Predicate createFileLanguagePredicate(String expression) {
        Language language = getCamelContext().resolveLanguage("file");
        return language.createPredicate(expression);
    }

    /**
     * Creates the associated name of the done file based on the given file name.
     * <p>
     * This method should only be invoked if a done filename property has been set on this endpoint.
     *
     * @param  fileName the file name
     * @return          name of the associated done file name
     */
    protected String createDoneFileName(String fileName) {
        String pattern = getDoneFileName();
        StringHelper.notEmpty(pattern, "doneFileName", pattern);

        // we only support ${file:name} or ${file:name.noext} as dynamic
        // placeholders for done files
        String path = FileUtil.onlyPath(fileName);
        String onlyName = Matcher.quoteReplacement(FileUtil.stripPath(fileName));

        pattern = pattern.replaceFirst("\\$\\{file:name\\}", onlyName);
        pattern = pattern.replaceFirst("\\$simple\\{file:name\\}", onlyName);
        pattern = pattern.replaceFirst("\\$\\{file:name.noext\\}", FileUtil.stripExt(onlyName, true));
        pattern = pattern.replaceFirst("\\$simple\\{file:name.noext\\}", FileUtil.stripExt(onlyName, true));

        // must be able to resolve all placeholders supported
        if (isSimpleLanguage(pattern)) {
            throw new ExpressionIllegalSyntaxException(fileName + ". Cannot resolve reminder: " + pattern);
        }

        String answer = pattern;
        if (ObjectHelper.isNotEmpty(path) && ObjectHelper.isNotEmpty(pattern)) {
            // done file must always be in same directory as the real file name
            answer = path + getFileSeparator() + pattern;
        }

        if (getConfiguration().needToNormalize()) {
            // must normalize path to cater for Windows and other OS
            answer = FileUtil.normalizePath(answer);
        }

        return answer;
    }

    /**
     * Is the given file a done file?
     * <p>
     * This method should only be invoked if a done filename property has been set on this endpoint.
     *
     * @param  fileName the file name
     * @return          <code>true</code> if its a done file, <code>false</code> otherwise
     */
    protected boolean isDoneFile(String fileName) {
        String pattern = getDoneFileName();
        StringHelper.notEmpty(pattern, "doneFileName", pattern);

        if (!isSimpleLanguage(pattern)) {
            // no tokens, so just match names directly
            return pattern.equals(fileName);
        }

        // the static part of the pattern, is that a prefix or suffix?
        // it is a prefix if ${ start token is not at the start of the pattern
        boolean prefix = pattern.indexOf("${") > 0; // NOSONAR

        // remove dynamic parts of the pattern so we only got the static part
        // left
        pattern = pattern.replaceFirst("\\$\\{file:name\\}", "");
        pattern = pattern.replaceFirst("\\$simple\\{file:name\\}", "");
        pattern = pattern.replaceFirst("\\$\\{file:name.noext\\}", "");
        pattern = pattern.replaceFirst("\\$simple\\{file:name.noext\\}", "");

        // must be able to resolve all placeholders supported
        if (isSimpleLanguage(pattern)) {
            throw new ExpressionIllegalSyntaxException(fileName + ". Cannot resolve reminder: " + pattern);
        }

        if (prefix) {
            return fileName.startsWith(pattern);
        } else {
            return fileName.endsWith(pattern);
        }
    }

    private static boolean isSimpleLanguage(String pattern) {
        return StringHelper.hasStartToken(pattern, "simple");
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        // validate that the read lock options is valid for the process strategy
        if (!"none".equals(readLock) && !"off".equals(readLock)) {
            if (readLockTimeout > 0 && readLockTimeout <= readLockCheckInterval) {
                throw new IllegalArgumentException(
                        "The option readLockTimeout must be higher than readLockCheckInterval" + ", was readLockTimeout="
                                                   + readLockTimeout
                                                   + ", readLockCheckInterval=" + readLockCheckInterval
                                                   + ". A good practice is to let the readLockTimeout be at least 3 times higher than the readLockCheckInterval"
                                                   + " to ensure that the read lock procedure has enough time to acquire the lock.");
            }
        }
        if (isIdempotentReadLock() && idempotentRepository == null) {
            throw new IllegalArgumentException(
                    "IdempotentRepository must be configured when using readLock=" + readLock
                                               + ": set the idempotentRepository option (the read lock does not use the default"
                                               + " repository of idempotent=true or noop=true)");
        }
        if ("fileLock".equals(readLock) && FileUtil.isWindows()) {
            throw new IllegalArgumentException("The readLock=fileLock option is not supported on Windows");
        }

        if (antInclude != null) {
            if (antFilter == null) {
                antFilter = new AntFilter();
            }
            antFilter.setIncludes(antInclude);
        }
        if (antExclude != null) {
            if (antFilter == null) {
                antFilter = new AntFilter();
            }
            antFilter.setExcludes(antExclude);
        }
        if (antFilter != null) {
            antFilter.setCaseSensitive(antFilterCaseSensitive);
        }

        // initialize expressions
        if (fileName != null) {
            fileName.init(getCamelContext());
        }
        if (tempFileName != null) {
            tempFileName.init(getCamelContext());
        }
        if (move != null) {
            move.init(getCamelContext());
        }
        if (moveFailed != null) {
            moveFailed.init(getCamelContext());
        }
        if (preMove != null) {
            preMove.init(getCamelContext());
        }
        if (moveExisting != null) {
            moveExisting.init(getCamelContext());
        }
        if (idempotentKey != null) {
            idempotentKey.init(getCamelContext());
        }
    }

    @Override
    protected void doStart() throws Exception {
        // idempotent repository may be used by others, so add it as a service
        // so its stopped when CamelContext stops
        if (idempotentRepository != null) {
            getCamelContext().addService(idempotentRepository, true);
        }
        ServiceHelper.startService(inProgressRepository);
        super.doStart();
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        ServiceHelper.stopService(inProgressRepository);
    }
}
