package org.codehaus.mojo.flatten;

/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

import org.apache.maven.model.Model;

/**
 * This enum contains the predefined modes how to deal with {@link FlattenDescriptor additional POM elements} when
 * {@link FlattenMojo generating the flattened POM}.
 *
 * @author Joerg Hohwiller (hohwille at users.sourceforge.net)
 * @since 1.0.0-beta-2
 */
public enum FlattenMode {
    /**
     * For projects that want to keep all {@link FlattenDescriptor optional POM elements}.
     *
     * @deprecated confusing name, unstable contract.
     */
    @Deprecated
    minimum,

    /**
     * For Open-Source-Software projects that want to keep all {@link FlattenDescriptor optional POM elements} except
     * for {@link Model#getPluginRepositories() pluginRepositories}. The {@link Model#getRepositories() repositories}
     * are kept; to remove them, configure
     * <code>&lt;pomElements&gt;&lt;repositories&gt;remove&lt;/repositories&gt;&lt;/pomElements&gt;</code>.
     */
    oss,

    /**
     * Keeps all {@link FlattenDescriptor optional POM elements} that are required for
     * <a href="https://central.sonatype.org/publish/requirements/">publishing to Maven Central</a> through the
     * Central Portal.
     */
    ossrh,

    /**
     * Like {@link #ossrh} but additionally keeps {@link Model#getDependencyManagement() dependencyManagement} and
     * {@link Model#getProperties() properties}. Especially it will keep the {@link Model#getDependencyManagement()
     * dependencyManagement} <em>as-is</em> without resolving parent influences and import-scoped dependencies. This is
     * useful if your POM represents a <a href=
     * "http://maven.apache.org/guides/introduction/introduction-to-dependency-mechanism.html#Importing_Dependencies"
     * >BOM (Bill Of Material)</a> and you do not want to deploy it as is (to remove parent and resolve version
     * variables, etc.).
     */
    bom,

    /**
     * For a <code>pom</code> packaged BOM that inherits a parent for its build only. Publishes the
     * {@link Model#getDependencyManagement() dependencyManagement} of the source model, interpolated, including that
     * of any collapsed local parents, and removes the
     * {@link Model#getParent() parent}, {@link Model#getBuild() build} including its plugin management,
     * {@link Model#getProperties() properties}, {@link Model#getDependencies() dependencies},
     * {@link Model#getRepositories() repositories} and {@link Model#getProfiles() profiles}. Local
     * parents are collapsed only with <code>flattenRelativePathParent</code>; the local parent chain is the
     * publication boundary. Management inherited from
     * an external parent is never published. Import-scoped entries stay imports, so an importer still receives what
     * they manage. The mode is a contract: <code>pomElements</code> that change the handling of these elements are
     * rejected. <code>reactorArtifactsOnly</code> filters managed entries by full reactor membership and skip
     * properties, while retaining imports.
     *
     * @since 1.10.3
     */
    standaloneBom,

    /**
     * The default mode that removes all {@link FlattenDescriptor optional POM elements} except
     * {@link Model#getRepositories() repositories}.
     */
    defaults,

    /** Removes all {@link FlattenDescriptor optional POM elements}. */
    clean,

    /** Removes all {@link FlattenDescriptor optional POM elements} and dependencies. */
    fatjar,

    /** Only resolves variables revision, sha1 and changelist. Keeps everything else.
     * See <a href="https://maven.apache.org/maven-ci-friendly.html">Maven CI Friendly</a> for further details.
     */
    resolveCiFriendliesOnly,

    /**
     * {@link #resolveCiFriendliesOnly} for <code>pom</code> packaging, {@link #defaults} for every other packaging.
     * A parent POM keeps the build and management its children inherit; an artifact publishes a minimal consumer
     * POM. One setting in a shared parent then suits both kinds of child.
     */
    byPackaging;

    /**
     * @param packaging the project's packaging.
     * @return the mode {@link #byPackaging} selects for that packaging.
     */
    public static FlattenMode forPackaging(String packaging) {
        return "pom".equals(packaging) ? resolveCiFriendliesOnly : defaults;
    }

    /**
     * @return the {@link FlattenDescriptor} defined by this {@link FlattenMode}.
     */
    public FlattenDescriptor getDescriptor() {

        FlattenDescriptor descriptor = new FlattenDescriptor();
        switch (this) {
            case minimum:
                descriptor.setPluginRepositories(ElementHandling.expand);
            // $FALL-THROUGH$
            case bom:
                // MOJO-2041
                descriptor.setDependencyManagement(ElementHandling.keep);
                descriptor.setProperties(ElementHandling.expand);
            // $FALL-THROUGH$
            case oss:
                descriptor.setCiManagement(ElementHandling.expand);
                descriptor.setContributors(ElementHandling.expand);
                descriptor.setDistributionManagement(ElementHandling.expand);
                descriptor.setInceptionYear(ElementHandling.expand);
                descriptor.setIssueManagement(ElementHandling.expand);
                descriptor.setMailingLists(ElementHandling.expand);
                descriptor.setOrganization(ElementHandling.expand);
                descriptor.setPrerequisites(ElementHandling.expand);
            // $FALL-THROUGH$
            case ossrh:
                descriptor.setName(ElementHandling.expand);
                descriptor.setDescription(ElementHandling.expand);
                descriptor.setUrl(ElementHandling.expand);
                descriptor.setChildProjectUrlInheritAppendPath(ElementHandling.expand);
                descriptor.setScm(ElementHandling.expand);
                descriptor.setDevelopers(ElementHandling.expand);
            // $FALL-THROUGH$
            case defaults:
                descriptor.setRepositories(ElementHandling.expand);
                break;
            case fatjar:
                descriptor.setDependencies(ElementHandling.remove);
                break;
            case resolveCiFriendliesOnly:
                descriptor.setBuild(ElementHandling.interpolate);
                descriptor.setCiManagement(ElementHandling.interpolate);
                descriptor.setContributors(ElementHandling.interpolate);
                descriptor.setDependencies(ElementHandling.interpolate);
                descriptor.setDependencyManagement(ElementHandling.interpolate);
                descriptor.setDescription(ElementHandling.interpolate);
                descriptor.setDevelopers(ElementHandling.interpolate);
                descriptor.setDistributionManagement(ElementHandling.interpolate);
                descriptor.setInceptionYear(ElementHandling.interpolate);
                descriptor.setIssueManagement(ElementHandling.interpolate);
                descriptor.setMailingLists(ElementHandling.interpolate);
                descriptor.setModules(ElementHandling.interpolate);
                descriptor.setName(ElementHandling.interpolate);
                descriptor.setArtifactId(ElementHandling.interpolate);
                descriptor.setGroupId(ElementHandling.interpolate);
                descriptor.setPackaging(ElementHandling.interpolate);
                descriptor.setOrganization(ElementHandling.interpolate);
                descriptor.setParent(ElementHandling.resolve);
                descriptor.setPluginManagement(ElementHandling.interpolate);
                descriptor.setPluginRepositories(ElementHandling.interpolate);
                descriptor.setPrerequisites(ElementHandling.interpolate);
                descriptor.setProfiles(ElementHandling.interpolate);
                descriptor.setProperties(ElementHandling.interpolate);
                descriptor.setReporting(ElementHandling.interpolate);
                descriptor.setRepositories(ElementHandling.interpolate);
                descriptor.setScm(ElementHandling.interpolate);
                descriptor.setUrl(ElementHandling.interpolate);
                descriptor.setChildProjectUrlInheritAppendPath(ElementHandling.interpolate);
                descriptor.setVersion(ElementHandling.resolve);
                break;
            case standaloneBom:
                descriptor.setParent(ElementHandling.remove);
                descriptor.setDependencyManagement(ElementHandling.interpolate);
                descriptor.setBuild(ElementHandling.remove);
                descriptor.setPluginManagement(ElementHandling.remove);
                descriptor.setProperties(ElementHandling.remove);
                descriptor.setDependencies(ElementHandling.remove);
                descriptor.setRepositories(ElementHandling.remove);
                descriptor.setProfiles(ElementHandling.remove);
                break;
            case clean:
                // nothing to do...
                break;

            default:
                // nothing to do...Could not happen.
                break;
        }
        return descriptor;
    }
}
