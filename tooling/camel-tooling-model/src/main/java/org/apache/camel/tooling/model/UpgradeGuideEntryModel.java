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
package org.apache.camel.tooling.model;

import java.util.ArrayList;
import java.util.List;

/**
 * An entry of the Camel upgrade guides: one change that matters when upgrading to a release of Camel.
 */
public class UpgradeGuideEntryModel {

    protected String id;
    protected String change;
    protected String guide;
    protected String from;
    protected String to;
    protected String title;
    protected String group;
    protected String kind;
    protected String impact;
    protected boolean breaking;
    protected String summary;
    protected String text;
    protected String url;
    protected List<String> components = new ArrayList<>();
    protected List<String> eips = new ArrayList<>();

    /**
     * The id of the entry, unique in the catalog: the release of its section, a slash and the slug of its title, such
     * as {@code 4.22.3/camel-ftp-sftp-uses-remote-file-and-directory-names-as-given}.
     */
    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    /**
     * The id of the change the entry is about: its own id, or for an entry of a patch release, the id of the entry of
     * the minor release that it is a backport of. Entries with the same change are about the same change.
     */
    public String getChange() {
        return change;
    }

    public void setChange(String change) {
        this.change = change;
    }

    /**
     * The minor version of the guide the entry is in, such as 4.22.
     */
    public String getGuide() {
        return guide;
    }

    public void setGuide(String guide) {
        this.guide = guide;
    }

    /**
     * The version the section of the entry upgrades from, such as 4.21 or 4.22.2.
     */
    public String getFrom() {
        return from;
    }

    public void setFrom(String from) {
        this.from = from;
    }

    /**
     * The version the section of the entry upgrades to, such as 4.22 or 4.22.3.
     */
    public String getTo() {
        return to;
    }

    public void setTo(String to) {
        this.to = to;
    }

    /**
     * The heading of the entry, as plain text.
     */
    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    /**
     * The heading the entry is grouped under, or null.
     */
    public String getGroup() {
        return group;
    }

    public void setGroup(String group) {
        this.group = group;
    }

    /**
     * What the entry is: change, deprecation or removal.
     */
    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    /**
     * What happens to an application that upgrades and changes nothing: breaking, behavior, deprecation or info; null
     * when the guide does not say.
     */
    public String getImpact() {
        return impact;
    }

    public void setImpact(String impact) {
        this.impact = impact;
    }

    /**
     * Whether the entry is a breaking change: its impact is breaking, or its heading or group says so.
     */
    public boolean isBreaking() {
        return breaking;
    }

    public void setBreaking(boolean breaking) {
        this.breaking = breaking;
    }

    /**
     * The first sentence of the entry, as plain text.
     */
    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    /**
     * The text of the entry, without its heading, as Markdown.
     */
    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    /**
     * The entry on the Camel website.
     */
    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    /**
     * The Maven artifact ids the entry is about, such as camel-ftp. Empty when the entry is about no module in
     * particular.
     */
    public List<String> getComponents() {
        return components;
    }

    public void setComponents(List<String> components) {
        this.components = components;
    }

    /**
     * The names of the EIPs the entry is about, as in the catalog, such as split and recipientList.
     */
    public List<String> getEips() {
        return eips;
    }

    public void setEips(List<String> eips) {
        this.eips = eips;
    }
}
