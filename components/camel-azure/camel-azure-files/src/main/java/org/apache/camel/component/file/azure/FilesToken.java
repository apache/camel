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
package org.apache.camel.component.file.azure;

import java.net.URISyntaxException;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

/**
 * Azure Files account or service SAS token.
 * <p>
 * The user delegation SAS token is not specified for Azure Files.
 *
 * @see com.azure.storage.common.implementation.Constants.UrlConstants
 * @see <a href="https://learn.microsoft.com/en-us/rest/api/storageservices/create-account-sas">Azure account SAS</a>
 * @see <a href="https://learn.microsoft.com/en-us/rest/api/storageservices/create-service-sas">Azure service SAS</a>
 */
@UriParams
final class FilesToken {

    @UriParam(label = "security", security = "secret",
              description = "The signed version (sv) of the SAS token for credentialType=AZURE_SAS: the storage service "
                            + "version that signs it, for example 2022-11-02. Azure requires it in every SAS token.")
    private String sv;
    @UriParam(label = "security", security = "secret",
              description = "The signed services (ss) of an account SAS token for credentialType=AZURE_SAS, for example f. "
                            + "The value must include f, the file service. Not used in a service SAS token.")
    private String ss;
    @UriParam(label = "security", security = "secret",
              description = "The signed resource types (srt) of an account SAS token for credentialType=AZURE_SAS: s for "
                            + "service, c for container (share or directory) and o for object (file), for example sco. Not "
                            + "used in a service SAS token.")
    private String srt;
    @UriParam(label = "security", security = "secret",
              description = "The signed permissions (sp) of the SAS token for credentialType=AZURE_SAS, for example rwdlc "
                            + "for read, write, delete, list and create.")
    private String sp;
    @UriParam(label = "security", security = "secret",
              description = "The signed expiry (se) of the SAS token for credentialType=AZURE_SAS: the UTC time in ISO 8601 "
                            + "format after which the token is no longer valid, for example 2023-06-18T22:29:13Z.")
    private String se;
    @UriParam(label = "security", security = "secret",
              description = "The signed start (st) of the SAS token for credentialType=AZURE_SAS: the UTC time in ISO 8601 "
                            + "format from which the token is valid. If the token has no start time, it is valid from the time "
                            + "that the file service receives the request.")
    private String st;
    @UriParam(label = "security", security = "secret",
              description = "The signed protocol (spr) of the SAS token for credentialType=AZURE_SAS: https, or https,http. "
                            + "The component always connects with HTTPS.")
    private String spr;
    @UriParam(label = "security", security = "secret",
              description = "The signature (sig) of the SAS token for credentialType=AZURE_SAS, Base64 encoded. It can be "
                            + "given URL-encoded, as it appears in the SAS token.")
    private String sig;
    @UriParam(label = "security", security = "secret",
              description = "The signed identifier (si) of a service SAS token for credentialType=AZURE_SAS: the name of a "
                            + "stored access policy on the share, which can hold the permissions and validity times of the "
                            + "token.")
    private String si;
    @UriParam(label = "security", security = "secret",
              description = "The signed resource (sr) of a service SAS token for credentialType=AZURE_SAS: s for a share or "
                            + "f for a file. Not used in an account SAS token.")
    private String sr;
    @UriParam(label = "security", security = "secret",
              description = "The signed directory depth (sdd) of a service SAS token for credentialType=AZURE_SAS. The "
                            + "component adds it to the token as given.")
    private String sdd;
    @UriParam(label = "security", security = "secret",
              description = "The signed IP (sip) of the SAS token for credentialType=AZURE_SAS: the IP address or range of "
                            + "IP addresses that requests with the token must come from, for example 168.1.5.65 or "
                            + "168.1.5.60-168.1.5.70.")
    private String sip;

    /**
     * The signed version (sv) of the SAS token for credentialType=AZURE_SAS: the storage service version that signs it,
     * for example 2022-11-02. Azure requires it in every SAS token.
     */
    public void setSv(String sv) {
        this.sv = sv;
    }

    /**
     * The signed services (ss) of an account SAS token for credentialType=AZURE_SAS, for example f. The value must
     * include f, the file service. Not used in a service SAS token.
     */
    public void setSs(String ss) {
        this.ss = ss;
    }

    /**
     * The signed resource types (srt) of an account SAS token for credentialType=AZURE_SAS: s for service, c for
     * container (share or directory) and o for object (file), for example sco. Not used in a service SAS token.
     */
    public void setSrt(String srt) {
        this.srt = srt;
    }

    /**
     * The signed permissions (sp) of the SAS token for credentialType=AZURE_SAS, for example rwdlc for read, write,
     * delete, list and create.
     */
    public void setSp(String sp) {
        this.sp = sp;
    }

    /**
     * The signed expiry (se) of the SAS token for credentialType=AZURE_SAS: the UTC time in ISO 8601 format after which
     * the token is no longer valid, for example 2023-06-18T22:29:13Z.
     */
    public void setSe(String se) {
        this.se = se;
    }

    /**
     * The signed start (st) of the SAS token for credentialType=AZURE_SAS: the UTC time in ISO 8601 format from which
     * the token is valid. If the token has no start time, it is valid from the time that the file service receives the
     * request.
     */
    public void setSt(String st) {
        this.st = st;
    }

    /**
     * The signed protocol (spr) of the SAS token for credentialType=AZURE_SAS: https, or https,http. The component
     * always connects with HTTPS.
     */
    public void setSpr(String spr) {
        this.spr = spr;
    }

    /**
     * The signature (sig) of the SAS token for credentialType=AZURE_SAS, Base64 encoded. It can be given URL-encoded,
     * as it appears in the SAS token.
     */
    public void setSig(String sig) {
        this.sig = sig;
    }

    /**
     * The signed identifier (si) of a service SAS token for credentialType=AZURE_SAS: the name of a stored access
     * policy on the share, which can hold the permissions and validity times of the token.
     */
    public void setSi(String si) {
        this.si = si;
    }

    /**
     * The signed resource (sr) of a service SAS token for credentialType=AZURE_SAS: s for a share or f for a file. Not
     * used in an account SAS token.
     */
    public void setSr(String sr) {
        this.sr = sr;
    }

    /**
     * The signed directory depth (sdd) of a service SAS token for credentialType=AZURE_SAS. The component adds it to
     * the token as given.
     */
    public void setSdd(String sdd) {
        this.sdd = sdd;
    }

    /**
     * The signed IP (sip) of the SAS token for credentialType=AZURE_SAS: the IP address or range of IP addresses that
     * requests with the token must come from, for example 168.1.5.65 or 168.1.5.60-168.1.5.70.
     */
    public void setSip(String sip) {
        this.sip = sip;
    }

    boolean isInvalid() {
        return sig == null || sv == null || se == null || !(isAccountTokenForFilesService() || isFilesServiceToken());
    }

    private boolean isAccountTokenForFilesService() {
        return ss != null && ss.contains("f");
    }

    private boolean isFilesServiceToken() {
        return sr != null && (sr.contains("f") || sr.contains("s"));
    }

    // sv=2021-12-02&ss=f&srt=o&sp=rwdlc&se=2023-05-05T19:27:05Z&st=2023-04-28T11:27:05Z&spr=https&sig=TCU0PcBjrxRbKOW%2FLA7HrPLISin6FXLNkRtLvmxkvhY%3D"
    // params in Azure order
    public String toURIQuery() {
        try {
            return Stream
                    .of(e("sv", sv), e("ss", ss), e("srt", srt), e("sp", sp), e("se", se), e("st", st),
                            e("spr", spr), e("sig", sig), e("si", si), e("sr", sr), e("sdd", sdd), e("sip", sip))
                    .filter(Objects::nonNull)
                    .collect(Collectors.joining("&"));
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private String e(String param, String value) throws URISyntaxException {
        if (value == null || value.isBlank()) {
            return null;
        }
        return param + "=" + FilesURIStrings.encodeTokenValue(value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(sdd, se, si, sig, sip, sp, spr, sr, srt, ss, st, sv);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null) {
            return false;
        }
        if (getClass() != obj.getClass()) {
            return false;
        }
        FilesToken other = (FilesToken) obj;
        return Objects.equals(sdd, other.sdd) && Objects.equals(se, other.se)
                && Objects.equals(si, other.si) && Objects.equals(sig, other.sig)
                && Objects.equals(sip, other.sip) && Objects.equals(sp, other.sp)
                && Objects.equals(spr, other.spr) && Objects.equals(sr, other.sr)
                && Objects.equals(srt, other.srt) && Objects.equals(ss, other.ss)
                && Objects.equals(st, other.st) && Objects.equals(sv, other.sv);
    }

    String getSv() {
        return sv;
    }

    String getSs() {
        return ss;
    }

    String getSrt() {
        return srt;
    }

    String getSp() {
        return sp;
    }

    String getSe() {
        return se;
    }

    String getSt() {
        return st;
    }

    String getSpr() {
        return spr;
    }

    String getSig() {
        return sig;
    }

    String getSi() {
        return si;
    }

    String getSr() {
        return sr;
    }

    String getSdd() {
        return sdd;
    }

    String getSip() {
        return sip;
    }

}
