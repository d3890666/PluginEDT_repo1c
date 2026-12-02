package dev.zigr.dt.team.ui.storage;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.xtext.naming.QualifiedName;

import com._1c.g5.v8.dt.common.Pair;
import com._1c.g5.v8.dt.core.platform.IExtensionProject;
import com._1c.g5.v8.dt.core.platform.IV8Project;
import com._1c.g5.v8.dt.core.platform.IV8ProjectManager;
import com._1c.g5.v8.dt.platform.services.core.infobases.IInfobaseAccessManager;
import com._1c.g5.v8.dt.platform.services.core.infobases.IInfobaseAccessSettings;
import com._1c.g5.v8.dt.platform.services.core.infobases.InfobaseAssociationContext;
import com._1c.g5.v8.dt.platform.services.core.infobases.sync.IConfigDumpInfoStore;
import com._1c.g5.v8.dt.platform.services.core.runtimes.environments.IResolvableRuntimeInstallation;
import com._1c.g5.v8.dt.platform.services.core.runtimes.execution.ComponentExecutorInfo;
import com._1c.g5.v8.dt.platform.services.core.runtimes.execution.IDesignerSessionThickClientLauncher;
import com._1c.g5.v8.dt.platform.services.core.runtimes.execution.ILaunchableRuntimeComponent;
import com._1c.g5.v8.dt.platform.services.core.runtimes.execution.IRuntimeComponentManager;
import com._1c.g5.v8.dt.platform.services.core.runtimes.execution.IRuntimeComponentTypes;
import com._1c.g5.v8.dt.platform.services.core.runtimes.execution.RuntimeExecutionException;
import com._1c.g5.v8.dt.platform.services.core.runtimes.execution.impl.RuntimeExecutionCommandBuilder;
import com._1c.g5.v8.dt.platform.services.model.InfobaseReference;
import com._1c.g5.v8.dt.platform.services.model.RuntimeInstallation;
import com._1c.g5.v8.dt.platform.version.Version;
import com._1c.g5.v8.dt.team.git.infobases.IGitBranchIssueDescriptor;
import com._1c.g5.wiring.ServiceAccess;
import com._1c.g5.wiring.ServiceSupplier;

public class Designer {

	private ServiceSupplier<IInfobaseAccessManager> infobaseAccessManagerSupplier = ServiceAccess
			.supplier(IInfobaseAccessManager.class, StorageUiPlugin.class);
	private ServiceSupplier<IRuntimeComponentManager> runtimeComponentManagerSupplier = ServiceAccess
			.supplier(IRuntimeComponentManager.class, StorageUiPlugin.class);
	private ServiceSupplier<IV8ProjectManager> v8ProjectManagerSupplier = ServiceAccess
			.supplier(IV8ProjectManager.class, StorageUiPlugin.class);
	private ServiceSupplier<IConfigDumpInfoStore> projectSettingsStoreSupplier = ServiceAccess
			.supplier(IConfigDumpInfoStore.class, StorageUiPlugin.class);

	private IGitBranchIssueDescriptor issueDescriptor;
	private IProject project;
	private Path rootDirectory;
	private Version version;
	private Pair<ILaunchableRuntimeComponent, IDesignerSessionThickClientLauncher> thickClient;
	private String extensionName;

	public Designer(IGitBranchIssueDescriptor issueDescriptor, String projectName, Path rootDirectory)
			throws CoreException, IOException, InterruptedException, RuntimeExecutionException {
		this.issueDescriptor = issueDescriptor;
		this.project = getV8ProjectManager().getProject(projectName).getProject();
		this.rootDirectory = rootDirectory;

		Optional<IResolvableRuntimeInstallation> installationOpt = getInfobaseAccessManager()
				.loadSelectedInstallation(project, issueDescriptor.getInfobase());
		if (installationOpt.isEmpty()) {
			IStatus status = StorageUiPlugin
					.createErrorStatus("Runtime installation not found for project: " + projectName);
			throw new CoreException(status);
		}
		IResolvableRuntimeInstallation actualInstallation = installationOpt.get();
		RuntimeInstallation thickClientComponent = actualInstallation
				.resolve(java.util.List.of(IRuntimeComponentTypes.THICK_CLIENT), null);
		version = thickClientComponent.getVersion();
		ComponentExecutorInfo<ILaunchableRuntimeComponent, IDesignerSessionThickClientLauncher> info = getRuntimeComponentManager()
				.resolveExecutor(ILaunchableRuntimeComponent.class, IDesignerSessionThickClientLauncher.class,
						thickClientComponent, IRuntimeComponentTypes.THICK_CLIENT);
		thickClient = new Pair<>(info.getComponent(), info.getExecutor());
		extensionName = getExtensionName();
	}

	private IInfobaseAccessManager getInfobaseAccessManager() {
		return infobaseAccessManagerSupplier.get();
	}

	private IRuntimeComponentManager getRuntimeComponentManager() {
		return runtimeComponentManagerSupplier.get();
	}

	private IV8ProjectManager getV8ProjectManager() {
		return v8ProjectManagerSupplier.get();
	}

	private IConfigDumpInfoStore getProjectSettingsStore() {
		return projectSettingsStoreSupplier.get();
	}

	public void dispose() {
		infobaseAccessManagerSupplier.close();
		runtimeComponentManagerSupplier.close();
		v8ProjectManagerSupplier.close();
		projectSettingsStoreSupplier.close();
	}

	public Version getVersion() {
		return version;
	}

	public void closeDesignerSession() throws RuntimeExecutionException {
		thickClient.second.closeDesignerSession(thickClient.first, issueDescriptor.getInfobase(), null);
	}

	private RuntimeExecutionCommandBuilder getCommandBuilder(Path log) throws CoreException {
		InfobaseReference infobase = issueDescriptor.getInfobase();
		IInfobaseAccessSettings settings = getInfobaseAccessManager().resolveSettings(infobase);
		File launchFile = thickClient.first.getFile();

		RuntimeExecutionCommandBuilder result = new RuntimeExecutionCommandBuilder(launchFile,
				RuntimeExecutionCommandBuilder.ThickClientMode.DESIGNER)
				.forInfobase(infobase, false).userName(settings.userName()).userPassword(settings.password())
				.disableStartupDialogs().interfaceLanguage("ru").logTo(log.toFile(), true);

		return result;
	}

	public boolean configDumpInfoOnly() throws CoreException, IOException, InterruptedException {
		if (!extensionName.isEmpty()) {
			return false;
		}

		Path log = rootDirectory.resolve("cdiOnlyOut.txt");

		RuntimeExecutionCommandBuilder command = getCommandBuilder(log)
				.exportXmlFromInfobase(rootDirectory).additionalParameters("-configDumpInfoOnly");

		Process process = command.start();
		int returnCode = process.waitFor();
		if (returnCode != 0) {
			IStatus status = StorageUiPlugin.createErrorStatus(readLogFile(log));
			throw new CoreException(status);
		}

		return true;
	}

	private void writeDebugLog(String msg) {
		// Отключено в релизной сборке
	}

	private String buildRepositoryParams(Settings storageSettings) {
		return "/ConfigurationRepositoryF " + storageSettings.getAddress()
				+ " /ConfigurationRepositoryN " + storageSettings.getUser()
				+ (storageSettings.getPassword().isEmpty() ? ""
						: " /ConfigurationRepositoryP " + storageSettings.getPassword());
	}

	public void loadConfigurationFromXml(Path sourceFolder, Path fileList)
			throws CoreException, IOException, InterruptedException {
		Path log = rootDirectory.resolve("loadCfgOut.txt");

		RuntimeExecutionCommandBuilder command = getCommandBuilder(log)
				.importXmlToInfobase(sourceFolder).fileList(fileList).updateConfigDumpInfo();

		Settings storageSettings = new Settings(project.getName());
		String repoParams = buildRepositoryParams(storageSettings);
		command.additionalParameters(repoParams);

		if (!extensionName.isEmpty()) {
			command.forExtension(extensionName);
		}

		writeDebugLog("=== LOAD CONFIG FROM XML ===" + System.lineSeparator()
				+ "SourceFolder: " + sourceFolder + System.lineSeparator()
				+ "FileList: " + fileList + System.lineSeparator()
				+ "FileList Content:" + System.lineSeparator() + Files.readString(fileList) + System.lineSeparator()
				+ "RepoParams: " + repoParams);

		Process process = command.start();
		int returnCode = process.waitFor();
		String logContent = readLogFile(log);
		writeDebugLog("ReturnCode: " + returnCode + System.lineSeparator() + "LogContent:" + System.lineSeparator() + logContent);

		if (returnCode == 0) {
			// актуализация ConfigDumpInfo.xml в ветке хранилища
			// В EDT 2025.2.3 метод storeConfigDumpInfo удалён платформой.
			// Обновление файла ConfigDumpInfo.xml конфигуратора всё равно происходит в
			// связи с вызовом .updateConfigDumpInfo() в команде пакетного режима 1С.
		} else {
			IStatus status = StorageUiPlugin.createErrorStatus(logContent);
			throw new CoreException(status);
		}
	}

	public void lockObjects(Map<QualifiedName, Boolean> lockObjects)
			throws IOException, CoreException, InterruptedException {
		// формирование файла со списком объектов для захвата
		Path lockObjectsList = rootDirectory.resolve("lockObjectsList.xml");
		String strTemplate = "<Object fullName = \"{0}\" includeChildObjects = \"{1}\" />";
		try (BufferedWriter writer = new BufferedWriter(
				new FileWriter(lockObjectsList.toString(), StandardCharsets.UTF_8))) {
			writer.append(
					"<Objects xmlns=\"http://v8.1c.ru/8.3/config/objects\" version=\"1.0\">" + System.lineSeparator());
			for (Map.Entry<QualifiedName, Boolean> entry : lockObjects.entrySet()) {
				QualifiedName key = entry.getKey();
				Boolean val = entry.getValue();
				String fullName = key.toString();
				if (fullName.endsWith(".Ext")) {
					fullName = fullName.substring(0, fullName.length() - 4);
				}
				if ("Configuration".equals(fullName)) {
					writer.append("<Configuration includeChildObjects = \"false\" />" + System.lineSeparator());
				} else {
					writer.append(
							MessageFormat.format(strTemplate, fullName, val.toString()) + System.lineSeparator());
				}
			}
			writer.append("</Objects>");
		} catch (IOException e) {
			throw e;
		}

		writeDebugLog("=== LOCK OBJECTS LIST XML ===" + System.lineSeparator() + Files.readString(lockObjectsList));

		Path log = rootDirectory.resolve("lockObjectsOut.txt");
		RuntimeExecutionCommandBuilder command = getCommandBuilder(log);
		Settings storageSettings = new Settings(project.getName());
		String additionalStartupParameters = buildRepositoryParams(storageSettings)
				+ " /ConfigurationRepositoryLock -Objects " + lockObjectsList.toString()
				+ "{0}";

		if (!extensionName.isEmpty()) {
			command.additionalParameters(
					MessageFormat.format(additionalStartupParameters, " -Extension " + extensionName));
		} else {
			command.additionalParameters(MessageFormat.format(additionalStartupParameters, ""));
		}

		Process process = command.start();
		int returnCode = process.waitFor();
		if (returnCode != 0) {
			if (!extensionName.isEmpty()) { // имя расширения могло быть переименовано в EDT
				Path logListExtNames = rootDirectory.resolve("listExtNamesOut.txt");
				command = getCommandBuilder(logListExtNames);
				command.listConfigurationExtensions();
				process = command.start();
				returnCode = process.waitFor();
				if (returnCode != 0) {
					IStatus status = StorageUiPlugin.createErrorStatus(Files.readString(logListExtNames));
					throw new CoreException(status);
				} else {
					try (BufferedReader reader = new BufferedReader(
							new FileReader(logListExtNames.toString(), StandardCharsets.UTF_8))) {
						String line;
						boolean extensionIsFound = false;
						while ((line = reader.readLine()) != null) {
							Path logExtensionLockObjects = rootDirectory.resolve("extensionObjectsOut.txt");
							command = getCommandBuilder(logExtensionLockObjects);
							command.additionalParameters(
									MessageFormat.format(additionalStartupParameters, " -Extension " + line));
							process = command.start();
							returnCode = process.waitFor();
							if (returnCode == 0) {
								extensionName = line;
								extensionIsFound = true;
								break;
							}
						}
						if (!extensionIsFound) {
							IStatus status = StorageUiPlugin
									.createErrorStatus("В ИБ не обнаружено расширение, подключенное к хранилищу "
											+ storageSettings.getAddress());
							throw new CoreException(status);
						}
					} catch (IOException e) {
						throw e;
					}
				}
			} else {
				String logContent = readLogFile(log);
				IStatus status = StorageUiPlugin.createErrorStatus("Ошибка при захвата объектов в хранилище:\n" + logContent);
				throw new CoreException(status);
			}
		}
	}

	private String readLogFile(Path log) {
		if (!Files.exists(log)) {
			return "Файл лога не найден.";
		}
		try {
			// Конфигуратор 1С часто пишет логи в зависимости от ОС или настроек в разных кодировках.
			// Попробуем прочитать как UTF-8, если не выйдет - как системную или UTF-16.
			List<String> lines = Files.readAllLines(log, StandardCharsets.UTF_8);
			return lines.stream()
					.filter(line -> !line.isBlank())
					.filter(line -> !line.contains("Завершение сеанса"))
					.filter(line -> !line.contains("Объект захвачен для редактирования:"))
					.filter(line -> !line.contains("Объект уже захвачен для редактирования:"))
					.filter(line -> !line.contains("Начало операции с хранилищем"))
					.filter(line -> !line.contains("Окончание операции с хранилищем"))
					.collect(Collectors.joining("\n"));
		} catch (Exception e) {
			try {
				return Files.readString(log);
			} catch (IOException e1) {
				return "Не удалось прочитать файл лога: " + e.getMessage();
			}
		}
	}

	public boolean isConfigurationSame() throws CoreException, IOException, InterruptedException {
		Path log = rootDirectory.resolve("compareCfgOut.txt");
		Path reportFile = rootDirectory.resolve("compareCfgReport.txt");

		RuntimeExecutionCommandBuilder command = getCommandBuilder(log);

		String additionalStartupParameters = "/CompareCfg "
				+ "-FirstConfigurationType {0} -SecondConfigurationType {1} "
				+ "-IncludeChangedObjects -IncludeDeletedObjects -IncludeAddedObjects "
				+ "-ReportType Brief -ReportFormat txt "
				+ "-ReportFile " + reportFile.toString();

		if (!extensionName.isEmpty()) {
			additionalStartupParameters = MessageFormat.format(additionalStartupParameters,
					"ExtensionConfiguration -FirstName " + extensionName,
					"ExtensionDBConfiguration -SecondName " + extensionName);
		} else {
			additionalStartupParameters = MessageFormat.format(additionalStartupParameters, "MainConfiguration",
					"DBConfiguration");
		}

		command.additionalParameters(additionalStartupParameters);

		Process process = command.start();
		int returnCode = process.waitFor();
		if (returnCode != 0) {
			IStatus status = StorageUiPlugin.createErrorStatus(readLogFile(log));
			throw new CoreException(status);
		}

		long lineCount = 0;
		try (BufferedReader reader = new BufferedReader(
				new FileReader(reportFile.toString(), StandardCharsets.UTF_16))) { // тут UTF_16 почему-то
			lineCount = reader.lines().count();
		} catch (IOException e) {
			throw e;
		}

		if (lineCount == 6) { // нет изменений
			return true;
		} else {
			return false;
		}
	}

	private String readRawLogFile(Path log) {
		if (!Files.exists(log)) {
			return "Файл лога не найден.";
		}
		try {
			byte[] bytes = Files.readAllBytes(log);
			if (bytes.length == 0) {
				return "";
			}
			String content;
			if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB
					&& (bytes[2] & 0xFF) == 0xBF) {
				content = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
			} else if (bytes.length >= 2 && (((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE)
					|| ((bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF))) {
				content = new String(bytes, StandardCharsets.UTF_16);
			} else {
				try {
					content = StandardCharsets.UTF_8.newDecoder()
							.onMalformedInput(CodingErrorAction.REPORT)
							.onUnmappableCharacter(CodingErrorAction.REPORT)
							.decode(ByteBuffer.wrap(bytes))
							.toString();
				} catch (CharacterCodingException e) {
					content = new String(bytes, Charset.defaultCharset());
				}
			}
			return content.trim();
		} catch (IOException e) {
			return "Не удалось прочитать файл лога: " + e.getMessage();
		}
	}

	public String updateConfigurationFromRepository() throws CoreException, IOException, InterruptedException {
		Path log = rootDirectory.resolve("updateRepoOut.txt");
		RuntimeExecutionCommandBuilder command = getCommandBuilder(log);
		Settings storageSettings = new Settings(project.getName());

		String params = buildRepositoryParams(storageSettings)
				+ " /ConfigurationRepositoryUpdateCfg -revised"
				+ (extensionName.isEmpty() ? "" : " -Extension " + extensionName);
		command.additionalParameters(params);

		Process process = command.start();
		int returnCode = process.waitFor();
		String logContent = readRawLogFile(log);

		String lower = logContent.toLowerCase(Locale.ROOT);
		boolean hasLockOrConflict = lower.contains("захвачен")
				|| lower.contains("заблокирован")
				|| lower.contains("невозможно обновить")
				|| lower.contains("используется другим");

		if (returnCode != 0 || hasLockOrConflict) {
			String reason = hasLockOrConflict
					? "Обновление из хранилища прервано: в конфигурации обнаружены захваченные или заблокированные объекты."
					: "Ошибка при обновлении конфигурации из хранилища (код возврата: " + returnCode + ").";
			IStatus status = StorageUiPlugin.createErrorStatus(
					reason + (logContent.isEmpty() ? "" : "\n\nЛог Конфигуратора:\n" + logContent));
			throw new CoreException(status);
		}

		return logContent;
	}

	public String getLatestRepositoryVersion() throws IOException, InterruptedException {
		Path log = rootDirectory.resolve("repoReportOut.txt");
		Path reportFile = rootDirectory.resolve("repoReport.txt");
		try {
			RuntimeExecutionCommandBuilder command = getCommandBuilder(log);
			Settings storageSettings = new Settings(project.getName());
			String params = buildRepositoryParams(storageSettings)
					+ " /ConfigurationRepositoryReport " + reportFile.toString() + " -NBegin -1"
					+ (extensionName.isEmpty() ? "" : " -Extension " + extensionName);
			command.additionalParameters(params);

			Process process = command.start();
			int returnCode = process.waitFor();
			if (returnCode == 0 && Files.exists(reportFile)) {
				return extractRepositoryVersion(readRawLogFile(reportFile));
			}
		} catch (CoreException | IOException e) {
			StorageUiPlugin.logError("Не удалось получить версию хранилища: " + e.getMessage(), e);
		}
		return null;
	}

	public static String extractRepositoryVersion(String text) {
		if (text == null || text.isBlank()) {
			return null;
		}
		Pattern pattern = Pattern.compile("(?im)(?:версия(?:\\s+хранилища)?\\s*:?\\s*|version\\s*:?\\s*)(\\d+)");
		Matcher matcher = pattern.matcher(text);
		String lastFound = null;
		while (matcher.find()) {
			lastFound = matcher.group(1);
		}
		return lastFound;
	}

	public void updateDatabaseConfiguration() throws CoreException, IOException, InterruptedException {
		Path log = rootDirectory.resolve("updateDbCfgOut.txt");
		RuntimeExecutionCommandBuilder command = getCommandBuilder(log).updateDatabaseConfiguration();
		if (!extensionName.isEmpty()) {
			command.forExtension(extensionName);
		}
		command.additionalParameters("-SessionTerminate force");

		Process process = command.start();
		int returnCode = process.waitFor();
		String logContent = readRawLogFile(log);
		if (returnCode != 0) {
			String reason = "Ошибка при обновлении конфигурации БД (код возврата: " + returnCode + ").";
			IStatus status = StorageUiPlugin.createErrorStatus(
					reason + (logContent.isEmpty() ? "" : "\n\nЛог Конфигуратора:\n" + logContent));
			throw new CoreException(status);
		}
	}

	public String getExtensionName() throws CoreException, IOException, InterruptedException {
		String result = "";
		IV8Project v8Project = getV8ProjectManager().getProject(project);
		if (v8Project instanceof IExtensionProject extensionProject) {
			result = extensionProject.getConfiguration().getName();
		}

		return result;
	}
}
