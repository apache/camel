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
package org.apache.camel.main.download;

import java.io.File;
import java.io.IOException;
import java.net.JarURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.apache.camel.util.FileUtil;

public class DependencyDownloaderClassLoader extends URLClassLoader {

    private static final URL[] EMPTY_URL_ARRAY = new URL[0];

    /**
     * The folder of the Kamelets in the camel-kamelets jar.
     */
    private static final String KAMELETS_DIR = "kamelets/";

    /**
     * The libraries the launcher has a few jars of, only because Citrus (the test plugin) needs them: Spring, and
     * Micrometer that Spring uses.
     */
    private static final List<String> OWN_PACKAGES = List.of("org.springframework.", "io.micrometer.");
    private static final List<String> OWN_DIRS = List.of("org/springframework/", "io/micrometer/");

    /**
     * The jars of the parent that were added to this class loader, which are not downloaded.
     */
    private final Set<String> parentJars = ConcurrentHashMap.newKeySet();
    private volatile boolean ownDownloaded;

    public DependencyDownloaderClassLoader(ClassLoader parent) {
        super(EMPTY_URL_ARRAY, parent);
    }

    public void addFile(File file) {
        try {
            // the folder of the jar in the Maven repository, or the name of a jar that is somewhere else
            String path = file.getPath().replace('\\', '/');
            if (OWN_DIRS.stream().anyMatch(path::contains) || file.getName().startsWith("spring-")
                    || file.getName().startsWith("micrometer-")) {
                ownDownloaded = true;
            }
            super.addURL(file.toURI().toURL());
        } catch (MalformedURLException e) {
            throw new DownloadException("Error adding JAR to classloader: " + file, e);
        }
    }

    /**
     * When a jar of Spring or Micrometer is downloaded, all the classes of both are loaded by this class loader, and
     * not by the parent. The launcher has a few of their jars for Citrus (the test plugin), and a class that the parent
     * loads does not see the libraries that are only downloaded, such as reactive-streams or the context-propagation of
     * Micrometer, and can be of another version than the downloaded ones (CAMEL-29161). It is both, as Spring uses
     * Micrometer. Any other class is loaded by the parent first, as usual.
     */
    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (ownDownloaded && OWN_PACKAGES.stream().anyMatch(name::startsWith)) {
            synchronized (getClassLoadingLock(name)) {
                Class<?> answer = findLoadedClass(name);
                if (answer == null) {
                    answer = findClassOrNull(name);
                }
                if (answer == null && addJarOfParent(name)) {
                    answer = findClassOrNull(name);
                }
                if (answer != null) {
                    if (resolve) {
                        resolveClass(answer);
                    }
                    return answer;
                }
            }
        }
        return super.loadClass(name, resolve);
    }

    private Class<?> findClassOrNull(String name) {
        try {
            return findClass(name);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    /**
     * Adds the jar of the parent that has the class: a jar that the parent has in the version asked for is not
     * downloaded.
     */
    private boolean addJarOfParent(String className) {
        ClassLoader parent = getParent();
        URL url = parent != null ? parent.getResource(className.replace('.', '/') + ".class") : null;
        if (url == null) {
            return false;
        }
        try {
            if (url.openConnection() instanceof JarURLConnection connection) {
                URL jar = connection.getJarFileURL();
                if (parentJars.add(jar.toString())) {
                    addURL(jar);
                    return true;
                }
            }
        } catch (IOException e) {
            // the class is then loaded by the parent
        }
        return false;
    }

    /**
     * A Kamelet is looked up in the downloaded jars first: the launcher may bundle a camel-kamelets jar of another
     * version, and camel-kamelets is only downloaded when the version asked for (--kamelets-version) is not that one
     * (CAMEL-27476). The same goes for the files of Spring and Micrometer, as for their classes. Any other resource is
     * looked up in the parent first, as usual.
     */
    @Override
    public URL getResource(String name) {
        if (name != null && (name.startsWith(KAMELETS_DIR) || ownDownloaded && OWN_DIRS.stream().anyMatch(name::startsWith))) {
            URL url = findResource(name);
            if (url != null) {
                return url;
            }
        }
        return super.getResource(name);
    }

    public List<String> getDownloaded() {
        return Arrays.stream(getURLs()).filter(u -> !parentJars.contains(u.toString()))
                .map(u -> FileUtil.stripPath(u.getFile())).collect(Collectors.toList());
    }
}
