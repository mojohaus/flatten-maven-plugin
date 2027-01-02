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

import javax.inject.Inject;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Queue;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.maven.RepositoryUtils;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.handler.manager.ArtifactHandlerManager;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Activation;
import org.apache.maven.model.Build;
import org.apache.maven.model.BuildBase;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.DependencyManagement;
import org.apache.maven.model.Exclusion;
import org.apache.maven.model.Model;
import org.apache.maven.model.Parent;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.model.Profile;
import org.apache.maven.model.Repository;
import org.apache.maven.model.RepositoryPolicy;
import org.apache.maven.model.building.DefaultModelBuildingRequest;
import org.apache.maven.model.building.FileModelSource;
import org.apache.maven.model.building.ModelBuildingException;
import org.apache.maven.model.building.ModelBuildingRequest;
import org.apache.maven.model.building.ModelBuildingResult;
import org.apache.maven.model.building.ModelProcessor;
import org.apache.maven.model.inheritance.InheritanceAssembler;
import org.apache.maven.model.interpolation.ModelInterpolator;
import org.apache.maven.model.io.xpp3.MavenXpp3Reader;
import org.apache.maven.model.io.xpp3.MavenXpp3Writer;
import org.apache.maven.model.merge.MavenModelMerger;
import org.apache.maven.model.profile.ProfileInjector;
import org.apache.maven.model.profile.ProfileSelector;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.apache.maven.rtinfo.RuntimeInformation;
import org.apache.maven.settings.Settings;
import org.codehaus.mojo.flatten.cifriendly.CiInterpolator;
import org.codehaus.mojo.flatten.cifriendly.CiModelInterpolator;
import org.codehaus.mojo.flatten.extendedinterpolation.ExtendedModelInterpolator;
import org.codehaus.mojo.flatten.model.resolution.FlattenModelResolver;
import org.codehaus.plexus.interpolation.InterpolationException;
import org.codehaus.plexus.interpolation.Interpolator;
import org.codehaus.plexus.interpolation.ObjectBasedValueSource;
import org.codehaus.plexus.interpolation.PrefixedObjectValueSource;
import org.codehaus.plexus.interpolation.PropertiesBasedValueSource;
import org.codehaus.plexus.interpolation.RegexBasedInterpolator;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.codehaus.plexus.util.xml.pull.XmlPullParserException;
import org.eclipse.aether.DefaultRepositorySystemSession;
import org.eclipse.aether.RepositoryException;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.RequestTrace;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.collection.CollectRequest;
import org.eclipse.aether.collection.CollectResult;
import org.eclipse.aether.collection.DependencyGraphTransformationContext;
import org.eclipse.aether.collection.DependencyGraphTransformer;
import org.eclipse.aether.graph.DependencyNode;
import org.eclipse.aether.graph.DependencyVisitor;
import org.eclipse.aether.resolution.ArtifactDescriptorRequest;
import org.eclipse.aether.resolution.ArtifactDescriptorResult;
import org.eclipse.aether.util.artifact.JavaScopes;
import org.eclipse.aether.util.graph.manager.DependencyManagerUtils;
import org.eclipse.aether.util.graph.transformer.ConflictResolver;
import org.xml.sax.Attributes;
import org.xml.sax.ext.DefaultHandler2;

/**
 * This MOJO realizes the goal <code>flatten</code> that generates the flattened POM and {@link #isUpdatePomFile()
 * potentially updates the POM file} so that the current {@link MavenProject}'s {@link MavenProject#getFile() file}
 * points to the flattened POM instead of the original <code>pom.xml</code> file. The flattened POM is a reduced version
 * of the original POM with the focus to contain only the important information for consuming it. Therefore information
 * that is only required for maintenance by developers and to build the project artifact(s) are stripped. Starting from
 * here we specify how the flattened POM is created from the original POM and its project:<br>
 * <table>
 * <caption></caption>
 * <tr>
 * <th>Element</th>
 * <th>Transformation</th>
 * <th>Note</th>
 * </tr>
 * <tr>
 * <td>{@link Model#getModelVersion() modelVersion}</td>
 * <td>Fixed to "4.0.0"</td>
 * <td>New maven versions will once be able to evolve the model version without incompatibility to older versions if
 * flattened POMs get deployed.</td>
 * </tr>
 * <tr>
 * <td>{@link Model#getGroupId() groupId}<br>
 * {@link Model#getArtifactId() artifactId}<br>
 * {@link Model#getVersion() version}<br>
 * {@link Model#getPackaging() packaging}</td>
 * <td>resolved</td>
 * <td>copied to the flattened POM but with inheritance from {@link Model#getParent() parent} as well as with all
 * variables and defaults resolved. These elements are technically required for consumption.</td>
 * </tr>
 * <tr>
 * <td>{@link Model#getLicenses() licenses}</td>
 * <td>resolved</td>
 * <td>copied to the flattened POM but with inheritance from {@link Model#getParent() parent} as well as with all
 * variables and defaults resolved. The licenses would not be required in flattened POM. However, they make sense for
 * publication and deployment and are important for consumers of your artifact.</td>
 * </tr>
 * <tr>
 * <td>{@link Model#getDependencies() dependencies}</td>
 * <td>resolved specially</td>
 * <td>flattened POM contains the actual dependencies of the project. Test dependencies are removed. Variables and
 * {@link Model#getDependencyManagement() dependencyManagement} is resolved to get fixed dependency attributes
 * (especially {@link Dependency#getVersion() version}). If {@link #isEmbedBuildProfileDependencies()
 * embedBuildProfileDependencies} is set to <code>true</code>, then also build-time driven {@link Profile}s will be
 * evaluated and may add {@link Dependency dependencies}. For further details see {@link Profile}s below. A
 * {@link Dependency#getSystemPath() systemPath} whose expressions are all environment variables or standard JVM
 * properties, such as <code>${java.home}</code>, is kept as declared, so that each consumer resolves it.</td>
 * </tr>
 * <tr>
 * <td>{@link Model#getProfiles() profiles}</td>
 * <td>resolved specially</td>
 * <td>only the {@link Activation} and the {@link Dependency dependencies} of a {@link Profile} are copied to the
 * flattened POM. If you set the parameter {@link #isEmbedBuildProfileDependencies() embedBuildProfileDependencies} to
 * <code>true</code> then only profiles {@link Activation activated} by {@link Activation#getJdk() JDK} or
 * {@link Activation#getOs() OS} will be added to the flattened POM while the other profiles are triggered by the
 * current build setup and if activated their impact on dependencies is embedded into the resulting flattened POM.
 * The profiles that a parent activates by JDK or OS are not copied. With the default handling of profiles and
 * dependencies, the build logs a warning if consumers then miss dependencies.</td>
 * </tr>
 * <tr>
 * <td>{@link Model#getName() name}<br>
 * {@link Model#getDescription() description}<br>
 * {@link Model#getUrl() url}<br>
 * {@link Model#getInceptionYear() inceptionYear}<br>
 * {@link Model#getOrganization() organization}<br>
 * {@link Model#getScm() scm}<br>
 * {@link Model#getDevelopers() developers}<br>
 * {@link Model#getContributors() contributors}<br>
 * {@link Model#getMailingLists() mailingLists}<br>
 * {@link Model#getPluginRepositories() pluginRepositories}<br>
 * {@link Model#getIssueManagement() issueManagement}<br>
 * {@link Model#getCiManagement() ciManagement}<br>
 * {@link Model#getDistributionManagement() distributionManagement}</td>
 * <td>configurable</td>
 * <td>Will be stripped from the flattened POM by default. You can configure all of the listed elements inside
 * <code>pomElements</code> that should be kept in the flattened POM (e.g. {@literal
 * <pomElements><name/><description/><developers/><contributors/></pomElements>}). For common use-cases there are
 * predefined modes available via the parameter <code>flattenMode</code> that should be used in preference.</td>
 * </tr>
 * <tr>
 * <td>{@link Model#getPrerequisites() prerequisites}</td>
 * <td>configurable</td>
 * <td>Like above but by default NOT removed if packaging is "maven-plugin".</td>
 * </tr>
 * <tr>
 * <td>{@link Model#getRepositories() repositories}</td>
 * <td>configurable</td>
 * <td>Like two above but by default NOT removed. If you want have it removed, you need to use the parameter
 * <code>pomElements</code> and configure the child element <code>repositories</code> with value <code>flatten</code>.
 * </td>
 * </tr>
 * <tr>
 * <td>{@link Model#getParent() parent}<br>
 * {@link Model#getBuild() build}<br>
 * {@link Model#getDependencyManagement() dependencyManagement}<br>
 * {@link Model#getProperties() properties}<br>
 * {@link Model#getModules() modules}<br>
 * {@link Model#getReporting() reporting}</td>
 * <td>configurable</td>
 * <td>These elements should typically be completely stripped from the flattened POM. However for ultimate flexibility
 * (e.g. if you only want to resolve variables in a POM with packaging pom) you can also configure to keep these
 * elements. We strictly recommend to use this feature with extreme care and only if packaging is pom (for "Bill of
 * Materials"). In the latter case you configure the parameter <code>flattenMode</code> to the value
 * <code>bom</code>.<br>
 * If the <code>build</code> element contains plugins in the <code>build/plugins</code> section which are configured to
 * load <a href="http://maven.apache.org/pom.html#Extensions">extensions</a>, a reduced <code>build</code> element
 * containing these plugins will be kept in the flattened pom.</td>
 * </tr>
 * </table>
 *
 * @author Joerg Hohwiller (hohwille at users.sourceforge.net)
 */
@Mojo(name = "flatten", requiresDependencyCollection = ResolutionScope.RUNTIME, threadSafe = true)
public class FlattenMojo extends AbstractFlattenMojo {

    /** Project context key for the POM file and original model the project had before the first flatten. */
    private static final String SOURCE_POM_KEY = FlattenMojo.class.getName() + ".sourcePom";

    private static final int INITIAL_POM_WRITER_SIZE = 4096;

    private static final Pattern NEW_LINE_PATTERN = Pattern.compile("\\n|\\r\\n?");

    private static final Pattern EXPRESSION_PATTERN = Pattern.compile("\\$\\{([^}]+)}");

    /** The names every consumer can resolve: environment variables and the properties each JVM defines. */
    private static final Pattern ENVIRONMENT_NAME_PATTERN =
            Pattern.compile("env\\..+|os\\.(name|arch|version)|user\\.(name|home|dir)|(file|path)\\.separator"
                    + "|java\\.(home|version|vendor|vendor\\.url|class\\.(version|path)|library\\.path|io\\.tmpdir)"
                    + "|java\\.(vm\\.)?specification\\.(version|vendor|name)|java\\.vm\\.(version|vendor|name)");

    /**
     * The {@link Settings} used to get active profile properties.
     */
    @Parameter(defaultValue = "${settings}", readonly = true, required = true)
    private Settings settings;

    /**
     * The {@link MavenSession} used to get user properties.
     */
    @Parameter(defaultValue = "${session}", readonly = true, required = true)
    private MavenSession session;

    /**
     * The Maven Project.
     */
    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    /**
     * The flag to indicate if the generated flattened POM shall be set as POM file to the current project. By default
     * this is only done for projects with packaging other than <code>pom</code>. You may want to also do this for
     * <code>pom</code> packages projects by setting this parameter to <code>true</code> or you can use
     * <code>false</code> in order to only generate the flattened POM but never set it as POM file. If
     * <code>flattenMode</code> is set to <code>bom</code>, <code>standaloneBom</code> or <code>resolveCiFriendliesOnly</code> (including
     * <code>byPackaging</code> on <code>pom</code> packaging) the default value will be <code>true</code>, also for
     * projects with packaging <code>pom</code>.
     */
    @Parameter(property = "updatePomFile")
    private Boolean updatePomFile;

    /**
     * Profiles activated by OS or JDK are valid ways to have different dependencies per environment. However, profiles
     * activated by property of file are less clear. When setting this parameter to <code>true</code>, the latter
     * dependencies will be written as direct dependencies of the project. <strong>This is not how Maven2 and Maven3
     * handles dependencies</strong>. When keeping this property <code>false</code>, all profiles will stay in the
     * flattened-pom.
     */
    @Parameter(defaultValue = "false")
    private Boolean embedBuildProfileDependencies;

    /**
     * The {@link MojoExecution} used to get access to the raw configuration of {@link #pomElements} as empty tags are
     * mapped to null.
     */
    @Parameter(defaultValue = "${mojo}", readonly = true, required = true)
    private MojoExecution mojoExecution;

    /**
     * The {@link Model} that defines how to handle additional POM elements. Please use <code>flattenMode</code> in
     * preference if possible. This parameter is only for ultimate flexibility.
     */
    @Parameter(required = false)
    private FlattenDescriptor pomElements;

    /**
     * Collapses a chain of repository-only parents into the flattened POM. Starting with the current project's
     * parent, the plugin follows {@code relativePath} while it resolves to a POM whose coordinates match the parent
     * reference. Each matching local parent's raw model is inherited into its child.
     * <p>
     * This lets a local parent act as a build-time template. Thin leaf POMs can record Java, platform, BOM, plugin, or
     * source-root properties for several release lines while sharing the dependencies and build logic that consume
     * those properties. Each line is flattened into a self-contained consumer POM:
     *
     * <pre>
     * Build-time source models                       Installed or deployed POMs
     *
     * Maven invocation selects model-critical ${line.properties}
     * local parent uses the same values
     *   +-- leaf: Java 21 / framework 4   -- flatten --> library:1.4
     *   +-- leaf: Java 25 / framework 5.0 -- flatten --> library:v5-1.4
     *   +-- leaf: Java 25 / framework 5.1 -- flatten --> library:v51-1.4
     * </pre>
     *
     * <p>
     * The source POMs and Maven reactor remain unchanged; only the POM used for installation or deployment is
     * flattened.
     * <p>
     * The first parent that is not resolved from the filesystem is retained as the flattened POM's parent, with an
     * explicitly empty {@code relativePath} so consumers resolve it from a repository. If the local chain ends without
     * another parent, the flattened POM has no parent.
     * <p>
     * If the retained parent's version still contains an expression, its groupId and artifactId are compared with
     * the parents in Maven's original and effective project models. When both match, the already resolved reactor
     * parent version is used. This supports parent versions supplied by core extensions without copying their
     * properties into the published POM. A different external parent promoted from a collapsed local chain takes its
     * version from the local parent's own effective model instead. Any retained parent whose version is missing or still contains an expression causes the goal to fail.
     * <p>
     * Enable this for build-only parent POMs that must not appear in installed or deployed child POMs. An absent parent,
     * an empty {@code relativePath}, a missing POM, or mismatched coordinates terminates the local chain. This allows
     * the setting and its execution to be inherited by every project in a reactor, including the highest local parent.
     * <p>
     * Every repository-only parent must form an independently resolvable effective model. Maven builds the reactor and
     * its parent projects before this goal can run, so a property needed to import a BOM or validate a plugin version
     * cannot be declared only by a child. Declare a compatible default in the local parent. For a non-default release
     * line, supply each differing model-critical value as a Maven user property ({@code -Dname=value}) for the whole
     * invocation before reactor collection. The leaf may repeat the value as source metadata; it is not relied on to
     * rebuild its parent's model. The plugin preserves the invocation's selection in the flattened child POM.
     * <p>
     * Profiles of local parents are copied into the flattened POM, merged by id into the child's own profiles, so
     * their activation is evaluated in each consumer's build. Otherwise only raw local parent models are inherited. Settings properties, super-POM defaults, and model-builder
     * expansion of imported BOMs are therefore not copied into the source model merely because a local parent is
     * collapsed. After a local parent is collapsed, the {@code flattenRelativePathParent} setting is removed from
     * a flattened artifact POM; a flattened parent POM ({@code pom} packaging) keeps it, so its consumers collapse
     * their own local parents. A project with no matching local parent retains its setting for its own consumers.
     * <p>
     * Enabling this parameter rebuilds the flattened POM in full. In combination with
     * {@link FlattenMode#resolveCiFriendliesOnly} it replaces the otherwise non-destructive interpolation-only
     * update, losing original formatting. The retained external parent reference is written with an empty
     * {@code relativePath} so consumers resolve it from a repository.
     *
     * @since 1.10.0
     */
    @Parameter(property = "flatten.flattenRelativePathParent", defaultValue = "false")
    private boolean flattenRelativePathParent;

    private boolean localParentCollapsed;

    /**
     * Enable with <code>flattenMode</code> set to <code>standaloneBom</code>. Keeps imported BOMs and managed entries
     * whose groupId and artifactId match a project in the full reactor, regardless of <code>-pl</code>. A project
     * with either the <code>maven.install.skip</code> or <code>maven.deploy.skip</code> property set to
     * <code>true</code> is excluded from the match. Skip settings in the install or deploy plugin's configuration
     * are ignored.
     *
     * @since 1.10.3
     */
    @Parameter(property = "flatten.reactorArtifactsOnly", defaultValue = "false")
    private boolean reactorArtifactsOnly;

    /**
     * Dictates whether dependency exclusions stanzas should be included in the flattened POM. By default exclusions
     * will be included in the flattened POM but if you wish to omit exclusions stanzas from being present then set
     * this configuration property to <code>true</code>.
     *
     * @since 1.3.0
     */
    @Parameter(defaultValue = "false", required = false)
    private boolean omitExclusions;

    /**
     * The different possible values for flattenMode:
     * <table border="1" summary="">
     * <thead>
     * <tr>
     * <td>Mode</td>
     * <td>Description</td>
     * </tr>
     * </thead> <tbody>
     * <tr>
     * <td>oss</td>
     * <td>For Open-Source-Software projects that want to keep all {@link FlattenDescriptor optional POM elements}
     * except for {@link Model#getPluginRepositories() pluginRepositories}. The {@link Model#getRepositories()
     * repositories} are kept; to remove them, configure
     * <code>&lt;pomElements&gt;&lt;repositories&gt;remove&lt;/repositories&gt;&lt;/pomElements&gt;</code>.</td>
     * <tr>
     * <td>ossrh</td>
     * <td>Keeps all {@link FlattenDescriptor optional POM elements} that are required for
     * <a href="https://central.sonatype.org/publish/requirements/">publishing to Maven Central</a> through the
     * Central Portal.</td>
     * </tr>
     * <tr>
     * <td>bom</td>
     * <td>Like <code>ossrh</code> but additionally keeps {@link Model#getDependencyManagement() dependencyManagement}
     * and {@link Model#getProperties() properties}. Especially it will keep the {@link Model#getDependencyManagement()
     * dependencyManagement} <em>as-is</em> without resolving parent influences and import-scoped dependencies. This is
     * useful if your POM represents a <a href=
     * "http://maven.apache.org/guides/introduction/introduction-to-dependency-mechanism.html#Importing_Dependencies"
     * >BOM (Bill Of Material)</a> and you do not want to deploy it as is (to remove parent and resolve version
     * variables, etc.).</td>
     * </tr>
     * <tr>
     * <td>defaults</td>
     * <td>The default mode that removes all {@link FlattenDescriptor optional POM elements} except
     * {@link Model#getRepositories() repositories}.</td>
     * </tr>
     * <tr>
     * <td>clean</td>
     * <td>Removes all {@link FlattenDescriptor optional POM elements}.</td>
     * </tr>
     * <tr>
     * <td>fatjar</td>
     * <td>Removes all {@link FlattenDescriptor optional POM elements} and all {@link Model#getDependencies()
     * dependencies}.</td>
     * </tr>
     * <tr>
     * <td>resolveCiFriendliesOnly</td>
     * <td>Only resolves variables revision, sha1 and changelist. Keeps everything else.
     * See <a href="https://maven.apache.org/maven-ci-friendly.html">Maven CI Friendly</a> for further details.</td>
     * </tr>
     * <tr>
     * <td>standaloneBom</td>
     * <td>For a <code>pom</code> packaged BOM that inherits a parent for its build only: keeps only the
     * interpolated <code>dependencyManagement</code> of the project and of the local
     * parents <code>flattenRelativePathParent</code> collapses, and removes the parent, build, plugin management,
     * properties, dependencies, repositories and profiles. Available since 1.10.3.</td>
     * </tr>
     * <tr>
     * <td>byPackaging</td>
     * <td><code>resolveCiFriendliesOnly</code> for <code>pom</code> packaging, <code>defaults</code> otherwise.
     * Available since 1.10.0.</td>
     * </tr>
     * </tbody>
     * </table>
     */
    @Parameter(property = "flatten.mode", required = false)
    private FlattenMode flattenMode;

    /**
     * The different possible values for flattenDependencyMode:
     * <table border="1" summary="">
     * <thead>
     * <tr>
     * <td>Mode</td>
     * <td>Description</td>
     * </tr>
     * </thead><tbody>
     * <tr>
     * <td>direct</td>
     * <td><p>Flatten only the direct dependency versions, excluding inherited dependencies from a parent module.</p>
     * <p>This was the default mode with Flatten Plugin in versions 1.4.0 up to 1.6.0.
     * </td>
     * </tr>
     * <tr>
     * <td>inherited</td>
     * <td><p>Flatten the dependency versions, including inherited dependencies from a parent module</p>
     * <p>This is the default mode and compatible with Flatten Plugin prior to 1.2.0, this mode was called <tt>direct</tt> between versions 1.2.0 and 1.3.0.</p>
     * </td>
     * </tr>
     * <tr>
     * <td>all</td>
     * <td><p>Flatten both direct and transitive dependencies. This will examine the full dependency tree, and pull up
     * all transitive dependencies as a direct dependency, and setting their versions appropriately.</p>
     * <p>This is recommended if you are releasing a library that uses dependency management to manage dependency
     * versions.</p></td>
     * </tr>
     * </tbody>
     * </table>
     */
    @Parameter(property = "flatten.dependency.mode", required = false)
    private FlattenDependencyMode flattenDependencyMode;

    /**
     * The core maven model readers/writers are discarding the comments of the pom.xml.
     * By setting keepCommentsInPom to true the current comments are moved to the flattened pom.xml.
     * Default value is false (= not re-adding comments).
     *
     * @since 1.3.0
     */
    @Parameter(property = "flatten.dependency.keepComments", required = false, defaultValue = "false")
    private boolean keepCommentsInPom;

    /**
     * If {@code true} the flatten goal will be skipped.
     *
     * @since 1.6.0
     */
    @Parameter(property = "flatten.flatten.skip", defaultValue = "false")
    private boolean skipFlatten;

    /**
     * The default operation to use when no element handling is given. Defaults to <code>flatten</code>.
     *
     * @since 1.6.0
     */
    @Parameter(property = "flatten.dependency.defaultOperation", required = false, defaultValue = "flatten")
    private ElementHandling defaultOperation;

    /**
     * The name of the variable that will be used as the project version for the resolveCiFriendliesOnly flatten mode.
     * Defaults to <code>revision</code>.
     *
     * @since 1.8.0
     */
    @Parameter(property = "flatten.revision.variable.name", required = false, defaultValue = "revision")
    private String revisionVariableName;

    @Inject
    private DirectDependenciesInheritanceAssembler inheritanceAssembler;

    @Inject
    private InheritanceAssembler modelInheritanceAssembler;

    /**
     * The {@link ModelInterpolator} used to resolve variables.
     */
    @Inject
    private ExtendedModelInterpolator extendedModelInterpolator;

    /**
     * The {@link ModelInterpolator} used to resolve variables.
     */
    @Inject
    private CiInterpolator modelCiFriendlyInterpolator;

    @Inject
    private ModelBuilderThreadSafetyWorkaround modelBuilderThreadSafetyWorkaround;

    @Inject
    private ModelProcessor modelProcessor;

    @Inject
    private RuntimeInformation runtimeInformation;

    @Inject
    private ArtifactHandlerManager artifactHandlerManager;

    @Inject
    private RepositorySystem repositorySystem;

    @Inject
    private ProfileSelector profileSelector;

    /**
     * The constructor.
     */
    public FlattenMojo() {
        super();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        if (shouldSkip()) {
            getLog().info("Flatten skipped.");
            return;
        }

        getLog().info("Generating flattened POM of project " + this.project.getId() + "...");

        if (this.flattenMode == FlattenMode.byPackaging) {
            this.flattenMode = FlattenMode.forPackaging(this.project.getPackaging());
        }
        if (this.reactorArtifactsOnly && this.flattenMode != FlattenMode.standaloneBom) {
            throw new MojoFailureException("reactorArtifactsOnly applies to flattenMode standaloneBom only, but "
                    + "flattenMode is " + this.flattenMode);
        }
        if (this.flattenMode == FlattenMode.standaloneBom && !"pom".equals(this.project.getPackaging())) {
            throw new MojoFailureException("flattenMode standaloneBom publishes a BOM and needs pom packaging, but "
                    + this.project.getId() + " has " + this.project.getPackaging() + " packaging");
        }

        inheritanceAssembler.flattenDependencyMode = this.flattenDependencyMode;

        // Always set, not just on the resolveCiFriendliesOnly fast path below: createInterpolatedPom and
        // createExtendedInterpolatedPom also call modelCiFriendlyInterpolator.interpolateModel(...) directly
        // (this is the flattenMode==resolveCiFriendliesOnly branch taken when pomElements != null), and without
        // this the pattern stays null, so CiModelInterpolator#interpolateInternal NPEs on src.contains(null).
        ((CiModelInterpolator) this.modelCiFriendlyInterpolator)
                .setRevisionVariablePattern(String.format("${%s}", revisionVariableName));

        restoreSourcePomIfFlattenedPomIsGone();
        File originalPomFile = getSourcePomFile();
        Model processedOriginalPom = getProcessedOriginalPom(originalPomFile);
        Path flattenedPomFile = getFlattenedPomFile();
        Model flattenedPom;
        /*
         * Non-destructive CI-friendly version flattening?
         *
         * NOTE: Regular flattening implies POM rebuilding from scratch, losing original formatting, ordering and
         * comments (`KeepCommentsInPom` itself is testament to this anything-but-ideal arrangement). Such side
         * effects are undesirable when it comes to POMs requiring just CI-friendly version interpolation, which are
         * typically expected to retain their original representation for later inspection. Despite far from elegant,
         * this dedicated solution ensures POMs are flattened non-destructively.
         */
        if (flattenMode == FlattenMode.resolveCiFriendliesOnly
                && this.pomElements == null
                && !this.flattenRelativePathParent
                && processedOriginalPom == null) {
            ModelsFactory modelsFactory = new ModelsFactory(originalPomFile);
            String modelEncoding = getModelEncoding(modelsFactory.getEffectivePom());
            String revisionVariablePattern = String.format("${%s}", revisionVariableName);

            // Load original POM content!
            String pomString;
            try {
                pomString = new String(Files.readAllBytes(originalPomFile.toPath()), modelEncoding);
            } catch (IOException e) {
                throw new MojoExecutionException("Original POM file loading FAILED: " + originalPomFile, e);
            }

            // Interpolate POM content!
            CiModelInterpolator interpolator = (CiModelInterpolator) this.modelCiFriendlyInterpolator;
            interpolator.setRevisionVariablePattern(revisionVariablePattern);
            Model originalPom = this.project.getModel();
            File projectDir = modelsFactory.getResolvedPom().getProjectDirectory();
            ModelBuildingRequest config = createModelBuildingRequest(originalPomFile);
            LoggingModelProblemCollector problems = new LoggingModelProblemCollector(getLog());
            pomString = interpolator.interpolateModelContent(pomString, originalPom, projectDir, config, problems);

            // Save flattened POM content!
            writeStringToFile(pomString, flattenedPomFile, modelEncoding);

            // Load flattened POM!
            flattenedPom = createOriginalPom(flattenedPomFile);
        } else {
            KeepCommentsInPom commentsOfOriginalPomFile = null;
            if (keepCommentsInPom) {
                commentsOfOriginalPomFile = KeepCommentsInPom.create(getLog(), originalPomFile);
            }
            Model sourcePom = this.flattenRelativePathParent
                    ? createPomWithFlattenedRelativePathParent(originalPomFile, processedOriginalPom)
                    : processedOriginalPom;
            flattenedPom = createFlattenedPom(originalPomFile, sourcePom);
            String headerComment = extractHeaderComment(originalPomFile);

            writePom(flattenedPom, flattenedPomFile, headerComment, commentsOfOriginalPomFile);
        }
        if (isUpdatePomFile()) {
            if (this.project.getContextValue(SOURCE_POM_KEY) == null) {
                this.project.setContextValue(
                        SOURCE_POM_KEY, new Object[] {originalPomFile, this.project.getOriginalModel()});
            }
            this.project.setPomFile(flattenedPomFile.toFile());
            this.project.setOriginalModel(flattenedPom);
        }
    }

    /**
     * An earlier execution in this build may have set the flattened POM as the project's POM file. If that file was
     * deleted since, typically by <code>clean</code> running after <code>flatten</code> in one invocation, flatten
     * again from the POM the project was loaded from.
     */
    private void restoreSourcePomIfFlattenedPomIsGone() {
        Object[] source = (Object[]) this.project.getContextValue(SOURCE_POM_KEY);
        File pomFile = this.project.getFile();
        if (source == null || pomFile == null || pomFile.exists()) {
            return;
        }
        getLog().debug("Flattened POM " + pomFile + " is gone, flattening again from " + source[0]);
        this.project.setPomFile((File) source[0]);
        this.project.setOriginalModel((Model) source[1]);
    }

    @Override
    protected boolean shouldSkipGoal() {
        return skipFlatten;
    }

    /**
     * This method extracts the XML header comment if available.
     *
     * @param xmlFile is the XML {@link File} to parse.
     * @return the XML comment between the XML header declaration and the root tag or <code>null</code> if NOT
     * available.
     * @throws MojoExecutionException if anything goes wrong.
     */
    protected String extractHeaderComment(File xmlFile) throws MojoExecutionException {

        try {
            SAXParser parser = SAXParserFactory.newInstance().newSAXParser();
            SaxHeaderCommentHandler handler = new SaxHeaderCommentHandler();
            parser.setProperty("http://xml.org/sax/properties/lexical-handler", handler);
            parser.parse(xmlFile, handler);
            return handler.getHeaderComment();
        } catch (Exception e) {
            throw new MojoExecutionException("Failed to parse XML from " + xmlFile, e);
        }
    }

    /**
     * Writes the given POM {@link Model} to the given {@link File}.
     *
     * @param pom           the {@link Model} of the POM to write.
     * @param pomFile       the {@link Path} where to write the given POM will be written to.
     *                      {@link File#getParentFile()
     *                      Parent directories} are {@link File#mkdirs() created} automatically.
     * @param headerComment is the content of a potential XML comment at the top of the XML (after XML declaration and
     *                      before root tag). May be <code>null</code> if not present and to be omitted in target POM.
     * @throws MojoExecutionException if the operation failed (e.g. due to an {@link IOException}).
     */
    protected void writePom(Model pom, Path pomFile, String headerComment, KeepCommentsInPom anOriginalCommentsPath)
            throws MojoExecutionException {

        // MavenXpp3Writer could internally add the comment but does not expose such feature to API!
        // Instead we have to write POM XML to String and do post processing on that :(
        MavenXpp3Writer pomWriter = new MavenXpp3Writer();
        StringWriter stringWriter = new StringWriter(INITIAL_POM_WRITER_SIZE);
        try {
            pomWriter.write(stringWriter, pom);
        } catch (IOException e) {
            throw new MojoExecutionException("Internal I/O error!", e);
        }
        StringBuffer buffer = stringWriter.getBuffer();
        if (!(headerComment == null || headerComment.isEmpty())) {
            int projectStartIndex = buffer.indexOf("<project");
            if (projectStartIndex >= 0) {
                buffer.insert(projectStartIndex, "<!--" + headerComment + "-->\n");
            } else {
                getLog().warn("POM XML post-processing failed: no project tag found!");
            }
        }
        String xmlString;
        if (anOriginalCommentsPath == null) {
            xmlString = buffer.toString();
        } else {
            xmlString = anOriginalCommentsPath.restoreOriginalComments(buffer.toString(), pom.getModelEncoding());
        }
        writeStringToFile(xmlString, pomFile, pom.getModelEncoding());
    }

    /**
     * Writes the given <code>data</code> to the given <code>file</code> using the specified <code>encoding</code>.
     *
     * @param data     is the {@link String} to write.
     * @param file     is the {@link Path} to write to.
     * @param encoding is the encoding to use for writing the file.
     * @throws MojoExecutionException if anything goes wrong.
     */
    protected void writeStringToFile(String data, Path file, String encoding) throws MojoExecutionException {
        data = NEW_LINE_PATTERN.matcher(data).replaceAll(System.lineSeparator());

        try {
            byte[] binaryData = data.getBytes(encoding);
            if (Files.isReadable(file) && Files.size(file) == binaryData.length) {
                try {
                    byte[] buffer = Files.readAllBytes(file);
                    if (Arrays.equals(buffer, binaryData)) {
                        getLog().debug("Arrays.equals( buffer, binaryData ) ");
                        return;
                    }
                    getLog().debug("Not Arrays.equals( buffer, binaryData ) ");
                } catch (IOException e) {
                    // ignore those exceptions, we will overwrite the file
                    getLog().debug("Issue reading file: " + file, e);
                }
            } else {
                getLog().debug("file: " + file + ", not exist or has the same length as binaryData.length: "
                        + binaryData.length);
            }
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(
                    file,
                    binaryData,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE);
        } catch (IOException e) {
            throw new MojoExecutionException("Failed to write to " + file, e);
        }
    }

    /**
     * This method creates the flattened POM what is the main task of this plugin.
     *
     * @param pomFile is the name of the original POM file to read and transform.
     * @return the {@link Model} of the flattened POM.
     * @throws MojoExecutionException if anything goes wrong (e.g. POM can not be processed).
     * @throws MojoFailureException   if anything goes wrong (logical error).
     */
    protected Model createFlattenedPom(File pomFile) throws MojoExecutionException, MojoFailureException {

        return createFlattenedPom(pomFile, null);
    }

    private Model createFlattenedPom(File pomFile, Model sourcePom)
            throws MojoExecutionException, MojoFailureException {

        ModelsFactory modelsFactory = new ModelsFactory(pomFile, sourcePom);

        Model flattenedPom = new Model();

        // keep original encoding (we could also normalize to UTF-8 here)
        String modelEncoding = getModelEncoding(
                this.flattenRelativePathParent ? modelsFactory.getOriginalPom() : modelsFactory.getEffectivePom());
        flattenedPom.setModelEncoding(modelEncoding);

        FlattenDescriptor descriptor = getFlattenDescriptor();

        for (PomProperty<?> property : PomProperty.getPomProperties()) {
            if (property.isElement()) {
                Model sourceModel = getSourceModel(descriptor, property, modelsFactory);
                if (sourceModel == null) {
                    if (property.isRequired()) {
                        throw new MojoFailureException(
                                "Property " + property.getName() + " is required and can not be removed!");
                    }
                } else {
                    property.copy(sourceModel, flattenedPom);
                }
            }
        }

        if (this.flattenRelativePathParent) {
            resolveParentVersionFromReactor(flattenedPom);
            validatePublishedParentVersion(flattenedPom.getParent());
        }
        dropCoordinatesInheritedFromParent(flattenedPom);
        if (this.reactorArtifactsOnly) {
            keepReactorArtifacts(flattenedPom);
        }
        // A published parent passes the setting on as policy for its consumers' own local parents.
        if (this.localParentCollapsed && !"pom".equals(flattenedPom.getPackaging())) {
            removeFlattenRelativePathParentConfiguration(flattenedPom);
        }
        warnAboutLostParentProfiles(descriptor, flattenedPom);

        return flattenedPom;
    }

    /**
     * Logs a warning if consumers lose dependencies because the flattened POM has no parent: the profiles that a parent
     * activates by JDK or OS are not copied. What such a profile gives a consumer depends on the properties, the
     * dependency management and the other profiles of all parents, which a flattened POM does not have, so a copy could
     * silently add a wrong dependency. An import of a BOM ignores its dependencies, so there is nothing to lose.
     */
    private void warnAboutLostParentProfiles(FlattenDescriptor descriptor, Model flattenedPom) {
        if (flattenedPom.getParent() != null
                || (this.flattenMode == FlattenMode.bom && "pom".equals(this.project.getPackaging()))
                || descriptor.getHandling(PomProperty.PROFILES) != ElementHandling.flatten
                || descriptor.getHandling(PomProperty.DEPENDENCIES) != ElementHandling.flatten
                || (flattenDependencyMode != null && flattenDependencyMode != FlattenDependencyMode.inherited)) {
            return;
        }
        Set<String> declaredProfiles =
                flattenedPom.getProfiles().stream().map(Profile::getId).collect(Collectors.toSet());
        Set<String> declaredDependencies = flattenedPom.getDependencies().stream()
                .map(Dependency::getManagementKey)
                .collect(Collectors.toSet());
        Map<String, String> managedScopes = new HashMap<>();
        if (this.project.getDependencyManagement() != null) {
            for (Dependency managed : this.project.getDependencyManagement().getDependencies()) {
                managedScopes.put(managed.getManagementKey(), managed.getScope());
            }
        }
        Predicate<Dependency> isLost = dependency -> {
            String key = dependency.getManagementKey();
            String scope = dependency.getScope() == null ? managedScopes.get(key) : dependency.getScope();
            return !"test".equals(scope)
                    && !"provided".equals(scope)
                    && !dependency.isOptional()
                    && !declaredDependencies.contains(key);
        };

        for (MavenProject parent = this.project.getParent(); parent != null; parent = parent.getParent()) {
            Model parentModel = parent.getOriginalModel();
            if (parentModel == null) {
                continue;
            }
            String lostProfiles = parentModel.getProfiles().stream()
                    .filter(profile -> !isBuildTimeDriven(profile.getActivation()))
                    .filter(profile -> !declaredProfiles.contains(profile.getId()))
                    .filter(profile -> profile.getDependencies().stream().anyMatch(isLost))
                    .map(Profile::getId)
                    .collect(Collectors.joining(", "));
            if (!lostProfiles.isEmpty()) {
                getLog().warn("Consumers of the flattened POM do not get the dependencies of these JDK or OS profiles"
                        + " of the parent " + parent.getGroupId() + ":" + parent.getArtifactId() + ": " + lostProfiles
                        + ". If they need them, declare the profiles in this project or keep the parent in the"
                        + " flattened POM.");
            }
        }
    }

    /**
     * <code>standaloneBom</code> is a publication contract, not a preset: <code>pomElements</code> may configure the
     * elements it leaves alone, but not change the handling of one it fixes, such as keeping the parent.
     */
    private static void rejectStandaloneBomOverrides(FlattenDescriptor pomElements) throws MojoFailureException {
        FlattenDescriptor contract = FlattenMode.standaloneBom.getDescriptor();
        List<String> conflicts = new ArrayList<>();
        for (Map.Entry<String, ElementHandling> fixed :
                contract.getName2handlingMap().entrySet()) {
            ElementHandling configured = pomElements.getName2handlingMap().get(fixed.getKey());
            if (configured != null && configured != fixed.getValue()) {
                conflicts.add(fixed.getKey() + "=" + configured + " (standaloneBom: " + fixed.getValue() + ")");
            }
        }
        if (!conflicts.isEmpty()) {
            throw new MojoFailureException(
                    "flattenMode standaloneBom fixes these pomElements, which are configured otherwise: " + conflicts);
        }
    }

    /**
     * @return the project's own POM file. An earlier execution that updated the POM file repointed the project at its
     *         flattened POM, which lives in another directory, so a relative parent path would no longer resolve.
     */
    private File getSourcePomFile() {
        Object[] source = (Object[]) this.project.getContextValue(SOURCE_POM_KEY);
        return source == null ? this.project.getFile() : (File) source[0];
    }

    /**
     * @return the project's original model before any execution of this goal replaced it with a flattened one.
     */
    private Model getSourceModel() {
        Object[] source = (Object[]) this.project.getContextValue(SOURCE_POM_KEY);
        return source == null ? this.project.getOriginalModel() : (Model) source[1];
    }

    private void resolveParentVersionFromReactor(Model flattenedPom) throws MojoExecutionException {
        Parent published = flattenedPom.getParent();
        Model originalModel = getSourceModel();
        Parent original = originalModel == null ? null : originalModel.getParent();
        Parent resolved = this.project.getModel().getParent();

        if (published == null || original == null || resolved == null) {
            return;
        }

        // A collapsed local parent may have promoted a different external parent.
        if (!sameParent(published, original) || !sameParent(published, resolved)) {
            return;
        }

        String version = published.getVersion();
        if (version == null || !version.contains("${")) {
            return;
        }

        String resolvedVersion = resolved.getVersion();
        if (resolvedVersion == null || resolvedVersion.contains("${")) {
            throw new MojoExecutionException("Unresolved reactor parent version: " + resolvedVersion);
        }

        published.setVersion(resolvedVersion);
    }

    private static boolean sameParent(Parent left, Parent right) {
        return Objects.equals(left.getGroupId(), right.getGroupId())
                && Objects.equals(left.getArtifactId(), right.getArtifactId());
    }

    private void keepReactorArtifacts(Model flattenedPom) {
        DependencyManagement management = flattenedPom.getDependencyManagement();
        if (management == null) {
            return;
        }
        List<MavenProject> reactor = this.session.getAllProjects();
        if (reactor == null) {
            reactor = this.session.getProjects();
        }
        Set<String> built = reactor.stream()
                .filter(p -> !"true".equals(p.getProperties().getProperty("maven.install.skip"))
                        && !"true".equals(p.getProperties().getProperty("maven.deploy.skip")))
                .map(p -> p.getGroupId() + ":" + p.getArtifactId())
                .collect(Collectors.toSet());
        management.setDependencies(management.getDependencies().stream()
                .filter(d -> "import".equals(d.getScope()) || built.contains(d.getGroupId() + ":" + d.getArtifactId()))
                .collect(Collectors.toList()));
    }

    static void validatePublishedParentVersion(Parent parent) throws MojoExecutionException {
        if (parent != null
                && (parent.getVersion() == null || parent.getVersion().contains("${"))) {
            throw new MojoExecutionException("Unresolved published parent version for " + parent.getGroupId() + ":"
                    + parent.getArtifactId() + ": " + parent.getVersion());
        }
    }

    /**
     * Removes the {@link Model#getGroupId() groupId} and {@link Model#getVersion() version} of the given POM if they
     * are identical to those of its {@link Model#getParent() parent}, so that they are inherited as in a hand-written
     * POM.
     *
     * @param pom is the {@link Model} to simplify.
     */
    private static void dropCoordinatesInheritedFromParent(Model pom) {
        Parent parent = pom.getParent();
        if (parent == null) {
            return;
        }
        if (parent.getGroupId() != null && parent.getGroupId().equals(pom.getGroupId())) {
            pom.setGroupId(null);
        }
        if (parent.getVersion() != null && parent.getVersion().equals(pom.getVersion())) {
            pom.setVersion(null);
        }
    }

    private void removeFlattenRelativePathParentConfiguration(Model flattenedPom) {
        removeFlattenRelativePathParentConfiguration(flattenedPom.getBuild());
        for (Profile profile : flattenedPom.getProfiles()) {
            removeFlattenRelativePathParentConfiguration(profile.getBuild());
        }
    }

    private void removeFlattenRelativePathParentConfiguration(BuildBase build) {
        if (build == null) {
            return;
        }
        removeFlattenRelativePathParentConfiguration(build.getPlugins());
        if (build.getPluginManagement() != null) {
            removeFlattenRelativePathParentConfiguration(
                    build.getPluginManagement().getPlugins());
        }
    }

    private void removeFlattenRelativePathParentConfiguration(List<Plugin> plugins) {
        for (Plugin plugin : plugins) {
            if (!"flatten-maven-plugin".equals(plugin.getArtifactId())) {
                continue;
            }
            plugin.setConfiguration(removeFlattenRelativePathParentConfiguration(plugin.getConfiguration()));
            for (PluginExecution execution : plugin.getExecutions()) {
                execution.setConfiguration(removeFlattenRelativePathParentConfiguration(execution.getConfiguration()));
            }
        }
    }

    private Object removeFlattenRelativePathParentConfiguration(Object configuration) {
        if (!(configuration instanceof Xpp3Dom)) {
            return configuration;
        }
        Xpp3Dom dom = (Xpp3Dom) configuration;
        for (int i = dom.getChildCount() - 1; i >= 0; i--) {
            if ("flattenRelativePathParent".equals(dom.getChild(i).getName())) {
                dom.removeChild(i);
            }
        }
        return dom.getChildCount() == 0 ? null : dom;
    }

    private Model createPomWithFlattenedRelativePathParent(File pomFile, Model processedOriginalPom)
            throws MojoExecutionException {
        Model child = processedOriginalPom == null ? createOriginalPom(pomFile.toPath()) : processedOriginalPom;
        Set<Path> visitedParents = new HashSet<>();
        Model collapsed = collapseRelativePathParent(child, pomFile.toPath(), visitedParents);
        localParentCollapsed = visitedParents.size() > 1;
        if (collapsed.getParent() != null) {
            collapsed.getParent().setRelativePath("");
        }
        return collapsed;
    }

    Model collapseRelativePathParent(Model child, Path pomPath, Set<Path> visitedParents)
            throws MojoExecutionException {
        if (!visitedParents.add(pomPath.toAbsolutePath().normalize())) {
            throw new MojoExecutionException("Cyclic local parent chain detected at " + pomPath
                    + "; local parents must not reference each other in a loop through relativePath.");
        }

        Parent parentReference = child.getParent();
        if (parentReference == null) {
            return child;
        }

        String relativePath = parentReference.getRelativePath();
        if (relativePath == null) {
            relativePath = "../pom.xml";
        } else if (relativePath.isEmpty()) {
            return child;
        }

        Path projectDirectory = pomPath.toAbsolutePath().getParent();
        Path parentPath = projectDirectory.resolve(relativePath).normalize();
        if (Files.isDirectory(parentPath)) {
            parentPath = parentPath.resolve("pom.xml");
        }
        if (!Files.isRegularFile(parentPath)) {
            return child;
        }

        Model localParent = createLocalParentPom(parentPath);
        Model resolvedLocalParent = localParent;
        // The local parent's effective model is built at most once per edge and reused below.
        Model effectiveLocalParent = null;
        if (!hasMatchingCoordinates(parentReference, localParent)
                && hasMatchingGroupAndArtifact(parentReference, localParent)
                && hasVersionExpression(getVersion(localParent))) {
            try {
                effectiveLocalParent = createEffectivePom(createModelBuildingRequest(parentPath.toFile()));
                resolvedLocalParent = effectiveLocalParent;
            } catch (MojoExecutionException e) {
                getLog().debug("Could not resolve local parent coordinates from its effective model", e);
            }
        }
        if (!hasMatchingCoordinates(parentReference, resolvedLocalParent)) {
            String message = "The POM at " + parentPath + " referenced by " + pomPath
                    + " has coordinates " + getGroupId(localParent) + ":"
                    + localParent.getArtifactId() + ":" + getVersion(localParent) + ", which do not match the "
                    + "expected parent " + parentReference.getGroupId() + ":" + parentReference.getArtifactId()
                    + ":" + parentReference.getVersion() + "; the flattened POM keeps that parent reference.";
            getLog().debug(message);
            return child;
        }

        if (effectiveLocalParent == null) {
            effectiveLocalParent = buildIndependentLocalParent(parentPath);
        }

        Model collapsedParent = collapseRelativePathParent(localParent, parentPath, visitedParents);

        LoggingModelProblemCollector problems = new LoggingModelProblemCollector(getLog());
        this.modelInheritanceAssembler.assembleModelInheritance(
                child, collapsedParent, createModelBuildingRequest(pomPath.toFile()), problems);
        inheritProfiles(child, collapsedParent);

        Parent promotedParent = collapsedParent.getParent();
        if (promotedParent == null) {
            child.setParent(null);
        } else {
            promotedParent = promotedParent.clone();
            if (hasVersionExpression(promotedParent.getVersion())) {
                Parent resolvedParent = effectiveLocalParent.getParent();
                if (resolvedParent != null
                        && resolvedParent.getVersion() != null
                        && sameParent(promotedParent, resolvedParent)
                        && !hasVersionExpression(resolvedParent.getVersion())) {
                    promotedParent.setVersion(resolvedParent.getVersion());
                }
            }
            promotedParent.setRelativePath("");
            child.setParent(promotedParent);
        }
        return child;
    }

    private Model buildIndependentLocalParent(Path parentPath) throws MojoExecutionException {
        try {
            return createEffectivePom(createModelBuildingRequest(parentPath.toFile()));
        } catch (MojoExecutionException e) {
            throw new MojoExecutionException(
                    "Local parent " + parentPath
                            + " is not independently resolvable. Maven builds parent projects before flatten runs; "
                            + "declare defaults in the parent for properties used by imported BOMs and versioned "
                            + "plugins, then override those defaults in release-line children.",
                    e);
        }
    }

    /**
     * Copies the collapsed parent's profiles into the child, so consumers evaluate their activation in their own build
     * as they would for an inherited parent. Parent profiles come first so the child's own profiles stay dominant; a
     * parent profile whose id the child also declares is merged into the child's profile, child dominant. Modules are
     * dropped because Maven never inherits them.
     */
    private void inheritProfiles(Model child, Model parent) {
        if (parent.getProfiles().isEmpty()) {
            return;
        }
        Map<String, Profile> childProfiles = new LinkedHashMap<>();
        for (Profile profile : child.getProfiles()) {
            childProfiles.put(profile.getId(), profile);
        }
        List<Profile> profiles = new ArrayList<>();
        for (Profile parentProfile : parent.getProfiles()) {
            Profile inherited = parentProfile.clone();
            inherited.setModules(new ArrayList<>());
            Profile childProfile = childProfiles.get(inherited.getId());
            if (childProfile == null) {
                profiles.add(inherited);
            } else {
                PROFILE_MERGER.merge(childProfile, inherited);
            }
        }
        profiles.addAll(child.getProfiles());
        child.setProfiles(profiles);
    }

    private static final ProfileMerger PROFILE_MERGER = new ProfileMerger();

    /** Exposes the protected profile merge of {@link MavenModelMerger}. */
    private static final class ProfileMerger extends MavenModelMerger {
        void merge(Profile target, Profile source) {
            mergeProfile(target, source, false, new HashMap<>());
        }
    }

    private boolean hasMatchingCoordinates(Parent reference, Model localParent) {
        return Objects.equals(reference.getGroupId(), getGroupId(localParent))
                && Objects.equals(reference.getArtifactId(), localParent.getArtifactId())
                && Objects.equals(reference.getVersion(), getVersion(localParent));
    }

    private boolean hasMatchingGroupAndArtifact(Parent reference, Model localParent) {
        return Objects.equals(reference.getGroupId(), getGroupId(localParent))
                && Objects.equals(reference.getArtifactId(), localParent.getArtifactId());
    }

    private boolean hasVersionExpression(String version) {
        return version != null && version.contains("${");
    }

    private String getGroupId(Model model) {
        if (model.getGroupId() != null) {
            return model.getGroupId();
        }
        return model.getParent() == null ? null : model.getParent().getGroupId();
    }

    private String getVersion(Model model) {
        if (model.getVersion() != null) {
            return model.getVersion();
        }
        return model.getParent() == null ? null : model.getParent().getVersion();
    }

    Model createEffectivePom(ModelBuildingRequest buildingRequest) throws MojoExecutionException {
        try {
            return createEffectivePomImpl(buildingRequest);
        } catch (Exception e) {
            throw new MojoExecutionException("failed to create the effective pom", e);
        }
    }

    private Model createCleanPom(Model effectivePom) throws MojoExecutionException {
        try {
            return createCleanPomImpl(effectivePom);
        } catch (Exception e) {
            throw new MojoExecutionException("failed to create a clean pom", e);
        }
    }

    private Model createInterpolatedPom(
            ModelBuildingRequest buildingRequest, Model originalPom, File projectDirectory) {
        LoggingModelProblemCollector problems = new LoggingModelProblemCollector(getLog());
        if (this.flattenMode == FlattenMode.resolveCiFriendliesOnly) {
            return this.modelCiFriendlyInterpolator.interpolateModel(
                    originalPom, projectDirectory, buildingRequest, problems);
        }
        return extendedModelInterpolator.interpolateModel(originalPom, projectDirectory, buildingRequest, problems);
    }

    private Model createExtendedInterpolatedPom(
            ModelBuildingRequest buildingRequest, Model originalPom, Model effectivePom, File projectDirectory) {
        LoggingModelProblemCollector problems = new LoggingModelProblemCollector(getLog());
        if (this.flattenMode == FlattenMode.resolveCiFriendliesOnly) {
            return this.modelCiFriendlyInterpolator.interpolateModel(
                    originalPom, projectDirectory, buildingRequest, problems);
        }
        final Model extendedInterpolatedPom = extendedModelInterpolator
                .interpolateModel(effectivePom, originalPom, projectDirectory, buildingRequest, problems)
                .clone();

        // interpolate parent explicitly because parent is excluded from interpolation
        if (effectivePom.getParent() != null) {
            extendedInterpolatedPom.setParent(effectivePom.getParent().clone());
        }

        return extendedInterpolatedPom;
    }

    /**
     * Retain Maven 3 model-processor contributions without replacing the source-format-preserving path for ordinary
     * POMs. Compare copies against the source model, using the existing CI-friendly interpolator for the expected
     * model. When the source omits {@code relativePath}, only Maven 3's default {@code ../pom.xml} is normalized for
     * comparison; an explicitly empty path stays distinct because it disables local parent lookup. Other changed
     * paths remain processor contributions. An omitted groupId inherited from the parent is also normalized. The
     * processed model returned for flattening is never normalized.
     * <p>
     * Maven 4 normalizes its original model itself (for example by adding the default parent {@code relativePath} or
     * interpolating CI-friendly versions), so a difference is not evidence of a model-processor contribution. Under
     * Maven 4 the source model is used and contributions made by Maven 4 model transformers are not preserved.
     */
    private Model getProcessedOriginalPom(File pomFile) throws MojoExecutionException {
        Model original = getSourceModel();
        if (original == null || !isMaven3()) {
            return null;
        }
        MavenXpp3Writer writer = new MavenXpp3Writer();
        try {
            Model sourcePom = createOriginalPom(pomFile.toPath());
            Model processedPom = new MavenXpp3Reader().read(new StringReader(writeModel(writer, original)));
            Model comparisonPom = processedPom.clone();
            normalizeMavenDefaultsForComparison(comparisonPom, sourcePom);

            if (hasSameContent(writer, comparisonPom, sourcePom)) {
                return null;
            }
            // Only resolveCiFriendliesOnly has a format-preserving path; every other mode rebuilds the POM anyway.
            if (flattenMode == FlattenMode.resolveCiFriendliesOnly) {
                ModelBuildingRequest request = createModelBuildingRequest(pomFile);
                Model interpolatedCoordinates = createInterpolatedPom(
                        request, sourcePom.clone(), project.getModel().getProjectDirectory());
                Model expectedPom = sourcePom.clone();
                expectedPom.setVersion(interpolatedCoordinates.getVersion());
                try {
                    resolveParentVersionFromReactor(expectedPom);
                } catch (MojoExecutionException e) {
                    getLog().debug("Could not resolve parent version while comparing Maven's original model", e);
                }
                normalizeMavenDefaultsForComparison(expectedPom, sourcePom);
                if (hasSameContent(writer, comparisonPom, expectedPom)) {
                    return null;
                }
            }
            return processedPom;
        } catch (IOException | XmlPullParserException e) {
            throw new MojoExecutionException("Error comparing the processed original model.", e);
        }
    }

    static void normalizeMavenDefaultsForComparison(Model comparisonPom, Model sourcePom) {
        Parent comparisonParent = comparisonPom.getParent();
        Parent sourceParent = sourcePom.getParent();
        // For comparison only, Maven 3's default represents an omitted source path. An explicit empty path is not
        // a default: it tells Maven to resolve the parent from a repository rather than from the file system.
        if (sourceParent != null
                && comparisonParent != null
                && sourceParent.getRelativePath() == null
                && ("../pom.xml".equals(comparisonParent.getRelativePath())
                        || comparisonParent.getRelativePath() == null)) {
            comparisonParent.setRelativePath(null);
        }
        if (sourcePom.getGroupId() != null
                && comparisonPom.getGroupId() == null
                && sourceParent != null
                && sourcePom.getGroupId().equals(sourceParent.getGroupId())) {
            comparisonPom.setGroupId(sourcePom.getGroupId());
        }
    }

    /**
     * Properties have no defined order, and on some JDKs copying a model changes the order they are written in, so they
     * are compared as maps. Everything else is compared as written.
     */
    private static boolean hasSameContent(MavenXpp3Writer writer, Model left, Model right) throws IOException {
        Model leftCopy = left.clone();
        Model rightCopy = right.clone();
        return removeProperties(leftCopy).equals(removeProperties(rightCopy))
                && writeModel(writer, leftCopy).equals(writeModel(writer, rightCopy));
    }

    private static List<Properties> removeProperties(Model model) {
        List<Properties> removed = new ArrayList<>();
        removed.add(model.getProperties());
        model.setProperties(new Properties());
        for (Profile profile : model.getProfiles()) {
            removed.add(profile.getProperties());
            profile.setProperties(new Properties());
        }
        return removed;
    }

    private static String writeModel(MavenXpp3Writer writer, Model model) throws IOException {
        StringWriter output = new StringWriter();
        writer.write(output, model);
        return output.toString();
    }

    private boolean isMaven3() {
        return runtimeInformation.getMavenVersion().startsWith("3.");
    }

    /**
     * Reads a local parent as Maven 3 does, through the active {@link ModelProcessor}, so that what an extension adds
     * to the parent is inherited by the flattened POM, as {@link #getProcessedOriginalPom} retains it for the project
     * itself. Under Maven 4 the source model is used, for the reasons given there.
     */
    private Model createLocalParentPom(Path pomFile) throws MojoExecutionException {
        if (!isMaven3()) {
            return createOriginalPom(pomFile);
        }
        Map<String, Object> options = new HashMap<>();
        options.put(ModelProcessor.IS_STRICT, Boolean.TRUE);
        options.put(ModelProcessor.SOURCE, new FileModelSource(pomFile.toFile()));
        try (InputStream input = Files.newInputStream(pomFile)) {
            return modelProcessor.read(input, options);
        } catch (IOException e) {
            throw new MojoExecutionException("Error reading local parent " + pomFile, e);
        }
    }

    private Model createOriginalPom(Path pomFile) throws MojoExecutionException {
        MavenXpp3Reader reader = new MavenXpp3Reader();
        try (InputStream input = Files.newInputStream(pomFile)) {
            return reader.read(input);
        } catch (IOException | XmlPullParserException e) {
            throw new MojoExecutionException("Error reading raw model.", e);
        }
    }

    /**
     * This method creates the clean POM as a {@link Model} where to copy elements from that shall be
     * {@link ElementHandling#flatten flattened}. Will be mainly empty but contains some the minimum elements that have
     * to be kept in flattened POM.
     *
     * @param effectivePom is the effective POM.
     * @return the clean POM.
     * @throws MojoExecutionException if anything goes wrong.
     */
    protected Model createCleanPomImpl(Model effectivePom) throws MojoExecutionException {
        Model cleanPom = new Model();

        cleanPom.setGroupId(effectivePom.getGroupId());
        cleanPom.setArtifactId(effectivePom.getArtifactId());
        cleanPom.setVersion(effectivePom.getVersion());
        cleanPom.setPackaging(effectivePom.getPackaging());
        cleanPom.setLicenses(effectivePom.getLicenses());
        // fixed to 4.0.0 forever :)
        cleanPom.setModelVersion("4.0.0");

        // plugins with extensions must stay
        Build build = effectivePom.getBuild();
        if (build != null) {
            for (Plugin plugin : build.getPlugins()) {
                if (plugin.isExtensions()) {
                    Build cleanBuild = cleanPom.getBuild();
                    if (cleanBuild == null) {
                        cleanBuild = new Build();
                        cleanPom.setBuild(cleanBuild);
                    }
                    Plugin cleanPlugin = new Plugin();
                    cleanPlugin.setGroupId(plugin.getGroupId());
                    cleanPlugin.setArtifactId(plugin.getArtifactId());
                    cleanPlugin.setVersion(plugin.getVersion());
                    cleanPlugin.setExtensions(true);
                    cleanBuild.addPlugin(cleanPlugin);
                }
            }
        }

        // transform profiles...
        Dependencies managedDependencies = new Dependencies();
        if (effectivePom.getDependencyManagement() != null
                && effectivePom.getDependencyManagement().getDependencies() != null) {
            managedDependencies.addAll(effectivePom.getDependencyManagement().getDependencies());
        }

        for (Profile profile : effectivePom.getProfiles()) {
            if (!isEmbedBuildProfileDependencies() || !isBuildTimeDriven(profile.getActivation())) {
                if (!isEmpty(profile.getDependencies()) || !isEmpty(profile.getRepositories())) {
                    List<Dependency> strippedDependencies = new ArrayList<>();
                    for (Dependency dep : profile.getDependencies()) {
                        Dependency parsedDep = dep.clone();
                        if (managedDependencies.contains(parsedDep)) {
                            // Like Maven, take from the management only what the dependency does not declare. An
                            // expression left here names a property of the profile, which the flattened POM lacks.
                            Dependency managedDep = managedDependencies.resolve(parsedDep);
                            if (isMissingOrExpression(parsedDep.getVersion()) && managedDep.getVersion() != null) {
                                parsedDep.setVersion(managedDep.getVersion());
                            }
                            if (isMissingOrExpression(parsedDep.getScope()) && managedDep.getScope() != null) {
                                parsedDep.setScope(managedDep.getScope());
                            }
                            if (parsedDep.getScope() == null) {
                                parsedDep.setScope("compile");
                            }
                            // Maven does not manage the optional flag
                            if (parsedDep.getOptional() == null) {
                                parsedDep.setOptional("false");
                            }
                            if (parsedDep.getExclusions().isEmpty()) {
                                for (Exclusion managedExclusion : managedDep.getExclusions()) {
                                    parsedDep.addExclusion(managedExclusion.clone());
                                }
                            }
                        }
                        Dependency flattenedDep = createFlattenedDependency(parsedDep);
                        if (flattenedDep != null) {
                            strippedDependencies.add(flattenedDep);
                        }
                    }
                    if (!strippedDependencies.isEmpty() || !isEmpty(profile.getRepositories())) {
                        Profile strippedProfile = new Profile();
                        strippedProfile.setId(profile.getId());
                        strippedProfile.setActivation(profile.getActivation());
                        strippedProfile.setDependencies(strippedDependencies.isEmpty() ? null : strippedDependencies);
                        strippedProfile.setRepositories(profile.getRepositories());
                        cleanPom.addProfile(strippedProfile);
                    }
                }
            }
        }

        // transform dependencies...
        List<Dependency> dependencies = createFlattenedDependencies(effectivePom);
        cleanPom.setDependencies(dependencies);
        return cleanPom;
    }

    private static boolean isMissingOrExpression(String value) {
        return value == null || EXPRESSION_PATTERN.matcher(value).find();
    }

    private Model getSourceModel(FlattenDescriptor descriptor, PomProperty<?> property, ModelsFactory modelsFactory)
            throws MojoExecutionException {

        ElementHandling handling = descriptor.getHandling(property);
        getLog().debug("Property " + property.getName() + " will be handled using " + handling + " in flattened POM.");
        return modelsFactory.getModel(handling);
    }

    /**
     * Creates a flattened {@link List} of {@link Repository} elements where those from super-POM are omitted.
     *
     * @param repositories is the {@link List} of {@link Repository} elements. May be <code>null</code>.
     * @return the flattened {@link List} of {@link Repository} elements or <code>null</code> if <code>null</code> was
     * given.
     */
    protected static List<Repository> createFlattenedRepositories(List<Repository> repositories) {
        if (repositories != null) {
            List<Repository> flattenedRepositories = new ArrayList<>(repositories.size());
            for (Repository repo : repositories) {
                // filter inherited repository section from super POM (see MOJO-2042)...
                if (!isCentralRepositoryFromSuperPom(repo)) {
                    flattenedRepositories.add(repo);
                }
            }
            return flattenedRepositories;
        }
        return null;
    }

    private FlattenDescriptor getFlattenDescriptor() throws MojoFailureException {
        FlattenDescriptor descriptor = this.pomElements;
        if (descriptor == null) {
            FlattenMode mode = this.flattenMode;
            if (mode == null) {
                mode = FlattenMode.defaults;
            } else if (this.flattenMode == FlattenMode.minimum) {
                getLog().warn("FlattenMode " + FlattenMode.minimum + " is deprecated!");
            }
            descriptor = mode.getDescriptor();
            if ("maven-plugin".equals(this.project.getPackaging())) {
                descriptor.setPrerequisites(ElementHandling.expand);
            }
        } else {
            if (descriptor.isEmpty()) {
                // legacy approach...
                // Can't use Model itself as empty elements are never null, so you can't recognize if it was set or not
                Xpp3Dom rawDescriptor = this.mojoExecution.getConfiguration().getChild("pomElements");
                descriptor = new FlattenDescriptor(rawDescriptor);
            }

            if (this.flattenMode == FlattenMode.standaloneBom) {
                rejectStandaloneBomOverrides(descriptor);
            }
            if (this.flattenMode != null) {
                descriptor = descriptor.merge(this.flattenMode.getDescriptor());
            }
        }
        if (this.flattenRelativePathParent && descriptor.getParent() != ElementHandling.remove) {
            // The collapsed model carries the promoted external parent; a handling such as the one
            // resolveCiFriendliesOnly sets would re-read Maven's resolved model and pick the local parent again.
            // A parent that is removed has nothing to promote, so it stays removed.
            descriptor.setParent(ElementHandling.interpolate);
        }
        descriptor.setDefaultOperation(defaultOperation);
        return descriptor;
    }

    private static String getModelEncoding(Model pom) {
        // keep original encoding (we could also normalize to UTF-8 here)
        String modelEncoding = pom.getModelEncoding();
        if (modelEncoding == null || modelEncoding.isEmpty()) {
            modelEncoding = "UTF-8";
        }
        return modelEncoding;
    }

    /**
     * This method determines if the given {@link Repository} section is identical to what is defined from the super
     * POM.
     *
     * @param repo is the {@link Repository} section to check.
     * @return <code>true</code> if maven central default configuration, <code>false</code> otherwise.
     */
    private static boolean isCentralRepositoryFromSuperPom(Repository repo) {
        if (repo != null) {
            if ("central".equals(repo.getId())) {
                RepositoryPolicy snapshots = repo.getSnapshots();
                return snapshots != null && !snapshots.isEnabled();
            }
        }
        return false;
    }

    private ModelBuildingRequest createModelBuildingRequest(File pomFile) {

        RequestTrace trace = new RequestTrace(pomFile);
        String context = mojoExecution.getExecutionId();
        FlattenModelResolver resolver = new FlattenModelResolver(
                session.getRepositorySession(),
                repositorySystem,
                trace,
                context,
                project.getRemoteProjectRepositories(),
                getReactorModelsFromSession());
        Properties userAndActiveExternalProfilesProperties = new Properties();
        userAndActiveExternalProfilesProperties.putAll(this.session.getUserProperties());
        this.settings.getProfiles().stream()
                .filter(p -> this.settings.getActiveProfiles().contains(p.getId())
                        && !this.session.getRequest().getInactiveProfiles().contains(p.getId()))
                .forEach(
                        activeProfile -> userAndActiveExternalProfilesProperties.putAll(activeProfile.getProperties()));

        List<String> activeProfiles = Stream.concat(
                        this.session.getRequest().getActiveProfiles().stream(),
                        this.settings.getActiveProfiles().stream())
                .collect(Collectors.toList());

        return new DefaultModelBuildingRequest()
                .setUserProperties(userAndActiveExternalProfilesProperties)
                .setSystemProperties(this.session.getSystemProperties())
                .setPomFile(pomFile)
                .setModelResolver(resolver)
                .setActiveProfileIds(activeProfiles)
                .setInactiveProfileIds(this.session.getRequest().getInactiveProfiles());
    }

    private List<MavenProject> getReactorModelsFromSession() {
        // robust approach for 'special' environments like m2e (Eclipse plugin) which don't provide allProjects
        List<MavenProject> models = this.session.getAllProjects();
        if (models == null) {
            models = this.session.getProjects();
        }
        if (models == null) {
            models = Collections.emptyList();
        }
        return models;
    }

    /**
     * Creates the effective POM for the given <code>pomFile</code> trying its best to match the core maven behaviour.
     *
     * @param buildingRequest {@link ModelBuildingRequest}
     * @return the parsed and calculated effective POM.
     * @throws MojoExecutionException if anything goes wrong.
     */
    protected Model createEffectivePomImpl(ModelBuildingRequest buildingRequest) throws MojoExecutionException {
        ModelBuildingResult buildingResult;
        try {
            ProfileInjector customInjector = (model, profile, request, problems) -> {
                Properties merged = new Properties();
                merged.putAll(model.getProperties());
                merged.putAll(profile.getProperties());
                model.setProperties(merged);

                // The profile is dominant when both declare a repository with the same id, as in Maven core.
                model.setRepositories(mergeRepositories(model.getRepositories(), profile.getRepositories()));
                model.setPluginRepositories(
                        mergeRepositories(model.getPluginRepositories(), profile.getPluginRepositories()));

                // Copied from org.apache.maven.model.profile.DefaultProfileInjector
                DependencyManagement profileDependencyManagement = profile.getDependencyManagement();
                if (profileDependencyManagement != null) {
                    DependencyManagement modelDependencyManagement = model.getDependencyManagement();
                    if (modelDependencyManagement == null) {
                        modelDependencyManagement = new DependencyManagement();
                        model.setDependencyManagement(modelDependencyManagement);
                    }

                    List<Dependency> src = profileDependencyManagement.getDependencies();
                    if (!src.isEmpty()) {
                        List<Dependency> tgt = modelDependencyManagement.getDependencies();
                        Map<Object, Dependency> mergedDependencies = new LinkedHashMap<>((src.size() + tgt.size()) * 2);

                        for (Dependency element : tgt) {
                            mergedDependencies.put(element.getManagementKey(), element);
                        }

                        for (Dependency element : src) {
                            String key = element.getManagementKey();
                            if (!mergedDependencies.containsKey(key)) {
                                mergedDependencies.put(key, element);
                            }
                        }

                        modelDependencyManagement.setDependencies(new ArrayList<>(mergedDependencies.values()));
                    }
                }
            };

            buildingResult = modelBuilderThreadSafetyWorkaround.build(buildingRequest, customInjector, profileSelector);
        } catch (ModelBuildingException e) {
            throw new MojoExecutionException(e.getMessage(), e);
        }

        Model effectivePom = buildingResult.getEffectiveModel();
        restoreSystemPathExpressions(buildingResult, effectivePom);

        // remove Repositories from super POM (central)
        effectivePom.setRepositories(createFlattenedRepositories(effectivePom.getRepositories()));
        return effectivePom;
    }

    /**
     * Puts the declared {@code systemPath} back into the system-scoped dependencies of the effective POM when it
     * refers only to the environment of the machine that resolves it ({@code ${env.*}} or JVM system properties such
     * as {@code ${java.home}}). Interpolating them would write the absolute paths of the build machine into the
     * flattened POM; a consumer resolves the expressions on its own machine, as for any other deployed POM.
     * Expressions that use model properties stay interpolated, as the flattened POM may not keep those properties.
     *
     * @param buildingResult the result holding the raw models of the lineage and their active profiles.
     * @param effectivePom the effective POM to update.
     */
    private void restoreSystemPathExpressions(ModelBuildingResult buildingResult, Model effectivePom) {
        Set<String> modelProperties = new HashSet<>();
        for (String modelId : buildingResult.getModelIds()) {
            Model rawModel = buildingResult.getRawModel(modelId);
            if (rawModel != null) {
                modelProperties.addAll(rawModel.getProperties().stringPropertyNames());
            }
            for (Profile profile : buildingResult.getActivePomProfiles(modelId)) {
                modelProperties.addAll(profile.getProperties().stringPropertyNames());
            }
        }
        Interpolator interpolator = createCoordinateInterpolator(effectivePom);
        restoreSystemPathExpressions(
                buildingResult, effectivePom.getDependencies(), false, modelProperties, interpolator);
        if (effectivePom.getDependencyManagement() != null) {
            restoreSystemPathExpressions(
                    buildingResult,
                    effectivePom.getDependencyManagement().getDependencies(),
                    true,
                    modelProperties,
                    interpolator);
        }
    }

    /**
     * Creates an interpolator for the coordinates of a declared dependency, with the lookup order of Maven's model
     * interpolation.
     */
    private Interpolator createCoordinateInterpolator(Model effectivePom) {
        RegexBasedInterpolator interpolator = new RegexBasedInterpolator();
        File basedir = this.project.getBasedir();
        if (basedir != null) {
            Properties basedirProperties = new Properties();
            basedirProperties.setProperty("basedir", basedir.getAbsolutePath());
            basedirProperties.setProperty("project.basedir", basedir.getAbsolutePath());
            interpolator.addValueSource(new PropertiesBasedValueSource(basedirProperties));
        }
        interpolator.addValueSource(
                new PrefixedObjectValueSource(Arrays.asList("project.", "pom."), effectivePom, false));
        if (this.session != null) {
            interpolator.addValueSource(new PropertiesBasedValueSource(this.session.getUserProperties()));
        }
        interpolator.addValueSource(new PropertiesBasedValueSource(effectivePom.getProperties()));
        if (this.session != null) {
            interpolator.addValueSource(new PropertiesBasedValueSource(this.session.getSystemProperties()));
        }
        interpolator.addValueSource(new ObjectBasedValueSource(effectivePom));
        return interpolator;
    }

    private void restoreSystemPathExpressions(
            ModelBuildingResult buildingResult,
            List<Dependency> dependencies,
            boolean managed,
            Set<String> modelProperties,
            Interpolator interpolator) {
        for (Dependency dependency : dependencies) {
            if (dependency.getSystemPath() == null) {
                continue;
            }
            String declared = findDeclaredSystemPath(buildingResult, dependency, managed, interpolator);
            if (declared != null && refersOnlyToEnvironment(declared, modelProperties)) {
                dependency.setSystemPath(declared);
            }
        }
    }

    /**
     * Looks up the {@code systemPath} a dependency was declared with, in the order Maven fills it in: first the
     * {@code dependencies} from the project to its farthest parent (only the project's own with
     * {@link FlattenDependencyMode#direct}), then the {@code dependencyManagement} along the same lineage, each model
     * before its active profiles. Profile {@code dependencies} are not merged into the effective POM, so they are not
     * searched.
     */
    private String findDeclaredSystemPath(
            ModelBuildingResult buildingResult, Dependency dependency, boolean managed, Interpolator interpolator) {
        List<String> modelIds = buildingResult.getModelIds();
        if (!managed) {
            List<String> inheriting =
                    flattenDependencyMode == FlattenDependencyMode.direct ? modelIds.subList(0, 1) : modelIds;
            for (String modelId : inheriting) {
                Model rawModel = buildingResult.getRawModel(modelId);
                String declared =
                        rawModel == null ? null : findSystemPath(rawModel.getDependencies(), dependency, interpolator);
                if (declared != null) {
                    return declared;
                }
            }
        }
        for (String modelId : modelIds) {
            List<DependencyManagement> sections = new ArrayList<>();
            Model rawModel = buildingResult.getRawModel(modelId);
            if (rawModel != null) {
                sections.add(rawModel.getDependencyManagement());
            }
            for (Profile profile : buildingResult.getActivePomProfiles(modelId)) {
                sections.add(profile.getDependencyManagement());
            }
            for (DependencyManagement section : sections) {
                String declared =
                        section == null ? null : findSystemPath(section.getDependencies(), dependency, interpolator);
                if (declared != null) {
                    return declared;
                }
            }
        }
        return null;
    }

    private static String findSystemPath(
            List<Dependency> declarations, Dependency dependency, Interpolator interpolator) {
        for (Dependency declared : declarations) {
            // a nearer declaration without a path leaves it to dependencyManagement, so the value has to match too
            if (declared.getSystemPath() != null
                    && declares(declared, dependency, interpolator)
                    && matches(declared.getSystemPath(), dependency.getSystemPath(), interpolator)) {
                return declared.getSystemPath();
            }
        }
        return null;
    }

    private static boolean declares(Dependency declared, Dependency effective, Interpolator interpolator) {
        return matches(declared.getArtifactId(), effective.getArtifactId(), interpolator)
                && matches(declared.getGroupId(), effective.getGroupId(), interpolator)
                && matches(declared.getType(), effective.getType(), interpolator)
                && matches(declared.getClassifier(), effective.getClassifier(), interpolator);
    }

    private static boolean matches(String declared, String effective, Interpolator interpolator) {
        if (declared == null || !declared.contains("${")) {
            return Objects.equals(declared, effective);
        }
        try {
            return Objects.equals(interpolator.interpolate(declared), effective);
        } catch (InterpolationException e) {
            // a recursive expression cannot be resolved, so it is compared as written
            return Objects.equals(declared, effective);
        }
    }

    private boolean refersOnlyToEnvironment(String systemPath, Set<String> modelProperties) {
        if (session == null) {
            return false;
        }
        Matcher matcher = EXPRESSION_PATTERN.matcher(systemPath);
        boolean found = false;
        while (matcher.find()) {
            found = true;
            String name = matcher.group(1);
            // not every system property: the consumer does not have those of the Maven launcher or MAVEN_OPTS
            boolean environment = !modelProperties.contains(name)
                    && !session.getUserProperties().containsKey(name)
                    && ENVIRONMENT_NAME_PATTERN.matcher(name).matches();
            if (!environment) {
                return false;
            }
        }
        return found;
    }

    /**
     * Merges the repositories of an active {@link Profile} into those of the {@link Model}, de-duplicated by
     * {@link Repository#getId() id}. The repository of the profile replaces a model repository with the same id.
     *
     * @param modelRepositories the repositories of the {@link Model}.
     * @param profileRepositories the repositories of the {@link Profile}.
     * @return the merged repositories, in the order of first appearance of their ids.
     */
    private static List<Repository> mergeRepositories(
            List<Repository> modelRepositories, List<Repository> profileRepositories) {
        if (profileRepositories == null || profileRepositories.isEmpty()) {
            return modelRepositories;
        }
        Map<String, Repository> merged = new LinkedHashMap<>();
        for (Repository repository : modelRepositories) {
            merged.put(repository.getId(), repository);
        }
        for (Repository repository : profileRepositories) {
            merged.put(repository.getId(), repository.clone());
        }
        return new ArrayList<>(merged.values());
    }

    /**
     * Null-safe check for {@link Collection#isEmpty()}.
     *
     * @param collection is the {@link Collection} to test. May be <code>null</code>.
     * @return <code>true</code> if <code>null</code> or {@link Collection#isEmpty() empty}, <code>false</code>
     * otherwise.
     */
    private boolean isEmpty(Collection<?> collection) {
        if (collection == null) {
            return true;
        }
        return collection.isEmpty();
    }

    /**
     * @return <code>true</code> if build-dependent profiles (triggered by OS or JDK) should be evaluated and their
     * effect (variables and dependencies) are resolved and embedded into the flattened POM while the profile
     * itself is stripped. Otherwise if <code>false</code> the profiles will remain untouched.
     */
    public boolean isEmbedBuildProfileDependencies() {
        return this.embedBuildProfileDependencies;
    }

    /**
     * @param activation is the {@link Activation} of a {@link Profile}.
     * @return <code>true</code> if the given {@link Activation} is build-time driven, <code>false</code> otherwise (if
     * it is triggered by OS or JDK).
     */
    protected static boolean isBuildTimeDriven(Activation activation) {

        if (activation == null) {
            return true;
        }
        return (activation.getJdk() == null || activation.getJdk().isEmpty()) && activation.getOs() == null;
    }

    /**
     * Creates the {@link List} of {@link Dependency dependencies} for the flattened POM. These are all resolved
     * {@link Dependency dependencies} except for those added from {@link Profile profiles}.
     *
     * @param effectiveModel is the effective POM {@link Model} to process.
     * @return the {@link List} of {@link Dependency dependencies}.
     * @throws MojoExecutionException if anything goes wrong.
     */
    protected List<Dependency> createFlattenedDependencies(Model effectiveModel) throws MojoExecutionException {
        List<Dependency> flattenedDependencies = new ArrayList<>();
        // resolve all direct and inherited dependencies...
        try {
            createFlattenedDependencies(effectiveModel, flattenedDependencies);
        } catch (Exception e) {
            throw new MojoExecutionException("unable to create flattened dependencies", e);
        }
        if (isEmbedBuildProfileDependencies()) {
            Model projectModel = this.project.getModel();
            Dependencies modelDependencies = new Dependencies();
            modelDependencies.addAll(projectModel.getDependencies());
            Set<String> activeProfileIds = new HashSet<>();
            for (Profile activeProfile : this.project.getActiveProfiles()) {
                activeProfileIds.add(activeProfile.getId());
            }
            Set<String> addedDependencyKeys = new HashSet<>();
            for (Dependency flattenedDependency : flattenedDependencies) {
                addedDependencyKeys.add(flattenedDependency.getManagementKey());
            }
            for (Profile profile : projectModel.getProfiles()) {
                // only the active profiles contributed their dependencies to the project model, the dependencies
                // of the other profiles must not be looked up there as they may share their key
                if (!activeProfileIds.contains(profile.getId())) {
                    continue;
                }
                // build-time driven activation (by property or file)?
                if (isBuildTimeDriven(profile.getActivation())) {
                    List<Dependency> profileDependencies = profile.getDependencies();
                    for (Dependency profileDependency : profileDependencies) {
                        if (modelDependencies.contains(profileDependency)) {
                            // our assumption here is that the profileDependency has been added to model because of
                            // this build-time driven profile. Therefore we need to add it to the flattened POM.
                            // Non build-time driven profiles will remain in the flattened POM with their dependencies
                            // and
                            // allow dynamic dependencies due to OS or JDK.
                            Dependency resolvedProfileDependency = modelDependencies.resolve(profileDependency);
                            if (!addedDependencyKeys.add(resolvedProfileDependency.getManagementKey())) {
                                continue;
                            }
                            if (omitExclusions) {
                                resolvedProfileDependency.setExclusions(Collections.emptyList());
                            }
                            flattenedDependencies.add(resolvedProfileDependency);
                        }
                    }
                }
            }
            getLog().debug("Resolved " + flattenedDependencies.size() + " dependency/-ies for flattened POM.");
        }
        return flattenedDependencies;
    }

    /**
     * Collects the resolved {@link Dependency dependencies} from the given <code>effectiveModel</code>.
     *
     * @param projectDependencies   is the effective POM {@link Model}'s current dependencies
     * @param flattenedDependencies is the {@link List} where to add the collected {@link Dependency dependencies}.
     */
    private void createFlattenedDependenciesDirect(
            List<Dependency> projectDependencies, List<Dependency> flattenedDependencies) {
        for (Dependency projectDependency : projectDependencies) {
            Dependency flattenedDependency = createFlattenedDependency(projectDependency);
            if (flattenedDependency != null) {
                flattenedDependencies.add(flattenedDependency);
            }
        }
    }

    /**
     * Collects the resolved direct and transitive {@link Dependency dependencies} from the given
     * <code>effectiveModel</code>.
     * The collected dependencies are stored in order, so that the leaf dependencies are prioritized in front of direct
     * dependencies.
     * In addition, every non-leaf dependencies will exclude its own direct dependency, since all transitive
     * dependencies
     * will be collected.
     * <p>
     * Transitive dependencies are all going to be collected and become a direct dependency. Maven should already
     * resolve
     * versions properly because now the transitive dependencies are closer to the artifact. However, when this artifact
     * is
     * being consumed, Maven Enforcer Convergence rule will fail because there may be multiple versions for the same
     * transitive dependency.
     * <p>
     * Typically, exclusion can be done by using the wildcard. However, a known Maven issue prevents convergence
     * enforcer from
     * working properly w/ wildcard exclusions. Thus, this will exclude each dependencies explicitly rather than using
     * the wildcard.
     *
     * @param projectDependencies   is the effective POM {@link Model}'s current dependencies
     * @param flattenedDependencies is the {@link List} where to add the collected {@link Dependency dependencies}.
     * @throws RepositoryException throws on conflict
     */
    private void createFlattenedDependenciesAll(
            List<Dependency> projectDependencies,
            List<Dependency> managedDependencies,
            List<Dependency> flattenedDependencies)
            throws RepositoryException {
        final Queue<DependencyNode> dependencyNodeLinkedList = new LinkedList<>();
        final Set<String> processedDependencies = new HashSet<>();
        final Artifact projectArtifact = this.project.getArtifact();

        CollectRequest collectRequest = new CollectRequest();
        collectRequest.setRepositories(project.getRemoteProjectRepositories());
        collectRequest.setRootArtifact(RepositoryUtils.toArtifact(projectArtifact));

        for (Dependency dependency : project.getDependencies()) {
            collectRequest.addDependency(RepositoryUtils.toDependency(
                    dependency, session.getRepositorySession().getArtifactTypeRegistry()));
        }

        for (Dependency dependency : managedDependencies) {
            collectRequest.addManagedDependency(RepositoryUtils.toDependency(
                    dependency, session.getRepositorySession().getArtifactTypeRegistry()));
        }

        DefaultRepositorySystemSession derived = new DefaultRepositorySystemSession(session.getRepositorySession());
        derived.setConfigProperty(ConflictResolver.CONFIG_PROP_VERBOSE, true);
        derived.setConfigProperty(DependencyManagerUtils.CONFIG_PROP_VERBOSE, true);

        CollectResult collectResult = repositorySystem.collectDependencies(derived, collectRequest);

        final DependencyNode root = collectResult.getRoot();

        removeTestDependencies(root);
        resolveConflicts(derived, root);

        final Set<String> directDependencyKeys = Stream.concat(
                        project.getDependencies().stream().map(this::getKey),
                        project.getArtifacts().stream().map(this::getKey))
                .collect(Collectors.toSet());

        root.accept(new DependencyVisitor() {
            @Override
            public boolean visitEnter(DependencyNode node) {
                if (root == node) {
                    return true;
                }

                if (node.getData().containsKey(ConflictResolver.NODE_DATA_WINNER)) {
                    // if this node has a conflict winner in data, it means this node lost in conflict
                    return false; // skip lost conflicts
                }

                if (JavaScopes.PROVIDED.equals(node.getDependency().getScope())) {
                    String dependencyKey = getKey(node.getDependency());
                    if (!directDependencyKeys.contains(dependencyKey)) {
                        return false; // skip non-direct provided ones
                    }
                }
                if (node.getDependency().isOptional()) {
                    return false; // skip optional ones
                }
                dependencyNodeLinkedList.add(node);
                return true;
            }

            @Override
            public boolean visitLeave(DependencyNode node) {
                return true;
            }
        });

        while (!dependencyNodeLinkedList.isEmpty()) {
            DependencyNode node = dependencyNodeLinkedList.poll();

            org.eclipse.aether.graph.Dependency d = node.getDependency();
            Artifact artifact = RepositoryUtils.toArtifact(node.getArtifact());

            Dependency dependency = new Dependency();
            dependency.setGroupId(artifact.getGroupId());
            dependency.setArtifactId(artifact.getArtifactId());
            dependency.setVersion(artifact.getBaseVersion());
            dependency.setClassifier(artifact.getClassifier());
            dependency.setOptional(d.isOptional());
            dependency.setScope(d.getScope());
            dependency.setType(artifact.getType());

            if (!omitExclusions) {
                List<Exclusion> exclusions = new LinkedList<>();

                org.eclipse.aether.artifact.Artifact aetherArtifact = new DefaultArtifact(
                        artifact.getGroupId(), artifact.getArtifactId(), null, artifact.getVersion());
                ArtifactDescriptorRequest request =
                        new ArtifactDescriptorRequest(aetherArtifact, project.getRemoteProjectRepositories(), null);
                ArtifactDescriptorResult artifactDescriptorResult =
                        repositorySystem.readArtifactDescriptor(this.session.getRepositorySession(), request);

                for (org.eclipse.aether.graph.Dependency artifactDependency :
                        artifactDescriptorResult.getDependencies()) {
                    if (JavaScopes.TEST.equals(artifactDependency.getScope())) {
                        continue;
                    }
                    Exclusion exclusion = new Exclusion();
                    exclusion.setGroupId(artifactDependency.getArtifact().getGroupId());
                    exclusion.setArtifactId(artifactDependency.getArtifact().getArtifactId());
                    exclusions.add(exclusion);
                }

                dependency.setExclusions(exclusions);
            }

            // convert dependency to string for the set, since Dependency doesn't implement equals, etc.
            String dependencyString = dependency.getManagementKey();

            if (!processedDependencies.add(dependencyString)) {
                continue;
            }

            Dependency flattenedDependency = createFlattenedDependency(dependency);
            if (flattenedDependency != null) {
                flattenedDependencies.add(flattenedDependency);
            }
        }
    }

    /**
     * Keep in sync with {@link #getKey(org.eclipse.aether.graph.Dependency)}
     * and {@link #getKey(Dependency)}.
     */
    private String getKey(Artifact a) {
        final String ext =
                artifactHandlerManager.getArtifactHandler(a.getType()).getExtension();
        return a.getGroupId() + ":" + a.getArtifactId() + ":" + ext
                + (a.getClassifier() != null ? ":" + a.getClassifier() : "");
    }

    /**
     * Keep in sync with {@link #getKey(org.eclipse.aether.graph.Dependency)}
     * and {@link #getKey(Artifact)}
     */
    private String getKey(Dependency d) {
        final String ext =
                artifactHandlerManager.getArtifactHandler(d.getType()).getExtension();
        return d.getGroupId() + ":" + d.getArtifactId() + ":" + ext
                + (d.getClassifier() != null ? ":" + d.getClassifier() : "");
    }

    /**
     * Keep in sync with {@link #getKey(Dependency)}
     * and {@link #getKey(Artifact)}.
     */
    private String getKey(org.eclipse.aether.graph.Dependency dependency) {
        final org.eclipse.aether.artifact.Artifact a = dependency.getArtifact();
        return a.getGroupId() + ":" + a.getArtifactId() + ":" + a.getExtension()
                + (a.getClassifier().isEmpty() ? "" : ":" + a.getClassifier());
    }

    /**
     * Collects the resolved {@link Dependency dependencies} from the given <code>effectiveModel</code>.
     *
     * @param effectiveModel        is the effective POM {@link Model} to process.
     * @param flattenedDependencies is the {@link List} where to add the collected {@link Dependency dependencies}.
     * @throws MojoExecutionException if anything goes wrong.
     */
    protected void createFlattenedDependencies(Model effectiveModel, List<Dependency> flattenedDependencies)
            throws MojoExecutionException {
        getLog().debug("Resolving dependencies of " + effectiveModel.getId());
        // this.project.getDependencies() already contains the inherited dependencies but also those from profiles
        // List<Dependency> projectDependencies = currentProject.getOriginalModel().getDependencies();
        List<Dependency> projectDependencies = effectiveModel.getDependencies();

        if (flattenDependencyMode == null
                || flattenDependencyMode == FlattenDependencyMode.direct
                || flattenDependencyMode == FlattenDependencyMode.inherited) {
            createFlattenedDependenciesDirect(projectDependencies, flattenedDependencies);
        } else if (flattenDependencyMode == FlattenDependencyMode.all) {
            try {
                createFlattenedDependenciesAll(
                        projectDependencies,
                        effectiveModel.getDependencyManagement() != null
                                ? effectiveModel.getDependencyManagement().getDependencies()
                                : Collections.emptyList(),
                        flattenedDependencies);
            } catch (Exception e) {
                throw new MojoExecutionException("caught exception when flattening dependencies", e);
            }
        }
    }

    /**
     * @param projectDependency is the project {@link Dependency}.
     * @return the flattened {@link Dependency} or <code>null</code> if the given {@link Dependency} is NOT relevant for
     * flattened POM.
     */
    protected Dependency createFlattenedDependency(Dependency projectDependency) {
        if (JavaScopes.TEST.equals(projectDependency.getScope())) {
            return null;
        }

        if (omitExclusions) {
            projectDependency.setExclusions(Collections.emptyList());
        }

        return projectDependency;
    }

    /**
     * @return <code>true</code> if the generated flattened POM shall be {@link MavenProject#setFile(java.io.File) set}
     * as POM artifact of the {@link MavenProject}, <code>false</code> otherwise.
     */
    public boolean isUpdatePomFile() {

        if (this.updatePomFile == null) {
            if (this.flattenMode == FlattenMode.bom
                    || this.flattenMode == FlattenMode.resolveCiFriendliesOnly
                    || this.flattenMode == FlattenMode.standaloneBom) {
                return true;
            }
            if ("pom".equals(this.project.getPackaging())) {
                getLog().info("Project POM file not updated to point to the flattened POM due to 'pom' packaging");
                return false;
            } else {
                return true;
            }
        } else {
            return this.updatePomFile;
        }
    }

    /**
     * Recursively removes all test-scoped dependencies from the given dependency node.
     *
     * @param node the root dependency node
     */
    private void removeTestDependencies(DependencyNode node) {
        Iterator<DependencyNode> it = node.getChildren().iterator();
        while (it.hasNext()) {
            DependencyNode child = it.next();
            org.eclipse.aether.graph.Dependency dep = child.getDependency();
            if (dep != null && "test".equals(dep.getScope())) {
                it.remove();
            } else {
                removeTestDependencies(child);
            }
        }
    }

    /**
     * Recursively clears previous conflict resolution data from the dependency tree.
     *
     * @param node the root dependency node
     */
    private void clearPreviousConflictResolution(DependencyNode node) {
        Iterator<DependencyNode> it = node.getChildren().iterator();
        while (it.hasNext()) {
            DependencyNode child = it.next();
            child.getData().clear();
            clearPreviousConflictResolution(child);
        }
    }

    /**
     * Resolves version conflicts in the dependency tree rooted at the given node.
     *
     * @param derived the repository system session
     * @param root    the root dependency node
     * @throws RepositoryException if an error occurs during conflict resolution
     */
    private void resolveConflicts(RepositorySystemSession derived, final DependencyNode root)
            throws RepositoryException {
        clearPreviousConflictResolution(root);

        DefaultDependencyGraphTransformationContext transformationContext =
                new DefaultDependencyGraphTransformationContext(derived);

        DependencyGraphTransformer transformer = derived.getDependencyGraphTransformer();
        transformer.transformGraph(root, transformationContext);
    }

    private final class ModelsFactory {
        private final File pomFile;
        private Model effectivePom;
        private Model originalPom;
        private Model resolvedPom;
        private Model interpolatedPom;
        private Model extendedInterpolatedPom;
        private Model cleanPom;

        private ModelsFactory(File pomFile) {
            this(pomFile, null);
        }

        private ModelsFactory(File pomFile, Model originalPom) {
            this.pomFile = pomFile;
            this.originalPom = originalPom;
        }

        public Model getEffectivePom() throws MojoExecutionException {
            if (effectivePom == null) {
                this.effectivePom = FlattenMojo.this
                        .createEffectivePom(createModelBuildingRequest(pomFile))
                        .clone();
            }
            return this.effectivePom;
        }

        public Model getOriginalPom() throws MojoExecutionException {
            if (this.originalPom == null) {
                this.originalPom = createOriginalPom(this.pomFile.toPath());
            }
            return this.originalPom;
        }

        public Model getResolvedPom() {
            if (this.resolvedPom == null) {
                this.resolvedPom = FlattenMojo.this.project.getModel();
            }
            return this.resolvedPom;
        }

        public Model getInterpolatedPom() throws MojoExecutionException {
            if (this.interpolatedPom == null) {
                this.interpolatedPom = createInterpolatedPom(
                                createModelBuildingRequest(pomFile),
                                getOriginalPom().clone(),
                                getResolvedPom().getProjectDirectory())
                        .clone();
            }
            return this.interpolatedPom;
        }

        public Model getExtendedInterpolatedPom() throws MojoExecutionException {
            if (this.extendedInterpolatedPom == null) {
                this.extendedInterpolatedPom = createExtendedInterpolatedPom(
                                createModelBuildingRequest(pomFile),
                                getOriginalPom().clone(),
                                getEffectivePom().clone(),
                                getResolvedPom().getProjectDirectory())
                        .clone();
            }
            return this.extendedInterpolatedPom;
        }

        public Model getCleanPom() throws MojoExecutionException {
            if (this.cleanPom == null) {
                this.cleanPom = createCleanPom(getEffectivePom().clone()).clone();
            }
            return this.cleanPom;
        }

        public Model getModel(ElementHandling handling) throws MojoExecutionException {
            switch (handling) {
                case expand:
                    return this.getEffectivePom();
                case keep:
                    return this.getOriginalPom();
                case resolve:
                    return this.getResolvedPom();
                case interpolate:
                    return this.getInterpolatedPom();
                case extended_interpolate:
                    return this.getExtendedInterpolatedPom();
                case flatten:
                    return this.getCleanPom();
                case remove:
                    return null;
                default:
                    throw new IllegalStateException(handling.toString());
            }
        }
    }

    /**
     * This class is a simple SAX handler that extracts the first comment located before the root tag in an XML
     * document.
     */
    private class SaxHeaderCommentHandler extends DefaultHandler2 {

        /**
         * <code>true</code> if root tag has already been visited, <code>false</code> otherwise.
         */
        private boolean rootTagSeen;

        /**
         * @see #getHeaderComment()
         */
        private String headerComment;

        /**
         * The constructor.
         */
        SaxHeaderCommentHandler() {

            super();
            this.rootTagSeen = false;
        }

        /**
         * @return the XML comment from the header of the document or <code>null</code> if not present.
         */
        public String getHeaderComment() {

            return this.headerComment;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void comment(char[] ch, int start, int length) {

            if (!this.rootTagSeen) {
                if (this.headerComment == null) {
                    this.headerComment = new String(ch, start, length);
                } else {
                    getLog().warn("Ignoring multiple XML header comment!");
                }
            }
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void startElement(String uri, String localName, String qName, Attributes attrs) {

            this.rootTagSeen = true;
        }
    }

    /**
     * Default implementation of {@link DependencyGraphTransformationContext}.
     * As maven libraries do not expose an implementation, we need to provide our own.
     */
    static class DefaultDependencyGraphTransformationContext implements DependencyGraphTransformationContext {

        private final RepositorySystemSession session;

        private final Map<Object, Object> map;

        DefaultDependencyGraphTransformationContext(RepositorySystemSession session) {
            this.session = session;
            this.map = new HashMap<>();
        }

        @Override
        public RepositorySystemSession getSession() {
            return session;
        }

        @Override
        public Object get(Object key) {
            return map.get(Objects.requireNonNull(key, "key cannot be null"));
        }

        @Override
        public Object put(Object key, Object value) {
            Objects.requireNonNull(key, "key cannot be null");
            if (value != null) {
                return map.put(key, value);
            } else {
                return map.remove(key);
            }
        }

        @Override
        public String toString() {
            return String.valueOf(map);
        }
    }
}
