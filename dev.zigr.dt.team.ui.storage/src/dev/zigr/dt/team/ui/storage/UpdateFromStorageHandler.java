package dev.zigr.dt.team.ui.storage;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.core.commands.IHandler;
import org.eclipse.core.commands.IHandlerListener;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.Adapters;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.SubMonitor;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.dialogs.ProgressMonitorDialog;
import org.eclipse.jface.operation.IRunnableWithProgress;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.Status;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.handlers.HandlerUtil;

import com._1c.g5.v8.dt.common.FileUtil;
import com._1c.g5.v8.dt.core.platform.IExtensionProject;
import com._1c.g5.v8.dt.core.platform.IV8Project;
import com._1c.g5.v8.dt.core.platform.IV8ProjectManager;
import com._1c.g5.v8.dt.platform.services.core.infobases.sync.IInfobaseSynchronizationManager;
import com._1c.g5.v8.dt.platform.services.core.infobases.sync.InfobaseSyncResolution;
import com._1c.g5.v8.dt.team.git.infobases.IGitBranchIssueDescriptor;
import com._1c.g5.wiring.ServiceAccess;
import com._1c.g5.wiring.ServiceSupplier;

public class UpdateFromStorageHandler implements IHandler {

	private static final DateTimeFormatter COMMIT_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

	private Shell shell;
	private IGitBranchIssueDescriptor issueDescriptor;

	@Override
	public Object execute(ExecutionEvent event) throws ExecutionException {
		shell = HandlerUtil.getActiveShell(event);
		final Display display = shell.getDisplay();

		IStructuredSelection selection = HandlerUtil.getCurrentStructuredSelection(event);
		Object firstElement = selection.getFirstElement();
		issueDescriptor = Adapters.adapt(firstElement, IGitBranchIssueDescriptor.class);
		if (issueDescriptor == null) {
			MessageDialog.openError(shell, "Ошибка", "Не удалось определить ветку и информационную базу для обновления.");
			return null;
		}

		Repository repository = issueDescriptor.getRepository();
		String storageBranch;
		String currentBranch;
		try {
			storageBranch = issueDescriptor.getBranch().getName();
			currentBranch = repository.getFullBranch();
		} catch (IOException e) {
			StorageUiPlugin.logError(e.getMessage(), e);
			MessageDialog.openError(shell, "Ошибка", "Не удалось определить текущую ветку Git: " + e.getMessage());
			return null;
		}

		// Контроль 1: активная ветка Git должна совпадать с веткой хранилища
		if (!storageBranch.equals(currentBranch)) {
			String shortStorageBranch = Repository.shortenRefName(storageBranch);
			String shortCurrentBranch = currentBranch != null ? Repository.shortenRefName(currentBranch) : "<не определена>";
			MessageDialog.openWarning(shell, "Неверная ветка Git",
					MessageFormat.format(
							"Текущая извлечённая ветка ({0}) не совпадает с выбранной веткой хранилища ({1}).\n\n"
									+ "Переключитесь на ветку «{1}» и повторите запуск обновления.",
							shortCurrentBranch, shortStorageBranch));
			return null;
		}

		// Контроль 2: рабочее дерево Git должно быть чистым
		try (Git git = new Git(repository)) {
			Status gitStatus = git.status().call();
			if (!gitStatus.isClean()) {
				MessageDialog.openWarning(shell, "Есть незакоммиченные изменения",
						"В рабочей директории Git обнаружены незакоммиченные или неотслеживаемые изменения.\n\n"
								+ "Перед обновлением ветки хранилища зафиксируйте (commit) или отмените текущие изменения.");
				return null;
			}
		} catch (Exception e) {
			StorageUiPlugin.logError(e.getMessage(), e);
			MessageDialog.openError(shell, "Ошибка Git", "Не удалось проверить статус репозитория Git: " + e.getMessage());
			return null;
		}

		// Поиск проектов V8 в репозитории, для которых настроено хранилище
		List<IProject> targetProjects = findConfiguredProjects(repository);
		if (targetProjects.isEmpty()) {
			MessageDialog.openWarning(shell, "Не найдены настройки хранилища",
					"В выбранном репозитории не найдено открытых проектов 1C:EDT с заполненным адресом хранилища.\n\n"
							+ "Откройте «Хранилище конфигурации -> Настройки» для нужного проекта и укажите параметры подключения.");
			return null;
		}

		// Единственное подтверждение пользователя перед запуском автоматического процесса
		if (!confirmStart(storageBranch, targetProjects)) {
			return null;
		}

		ProgressMonitorDialog progressDialog = new ProgressMonitorDialog(shell);
		try {
			progressDialog.run(true, true, new IRunnableWithProgress() {
				@Override
				public void run(IProgressMonitor monitor) throws InvocationTargetException, InterruptedException {
					try {
						performUpdate(repository, storageBranch, targetProjects, monitor, display);
					} catch (InterruptedException e) {
						throw e;
					} catch (Exception e) {
						throw new InvocationTargetException(e);
					}
				}
			});
		} catch (InvocationTargetException e) {
			Throwable cause = e.getCause();
			String errorMessage = cause != null && cause.getMessage() != null
					? cause.getMessage()
					: (cause != null ? cause.toString() : "Неизвестная ошибка");
			StorageUiPlugin.logError(errorMessage, cause);
			display.syncExec(() -> MessageDialog.openError(shell, "Ошибка обновления из хранилища", errorMessage));
		} catch (InterruptedException e) {
			StorageUiPlugin.logInfo("Операция обновления ветки из хранилища прервана пользователем");
		}

		return null;
	}

	private List<IProject> findConfiguredProjects(Repository repository) {
		List<IProject> mainProjects = new ArrayList<>();
		List<IProject> extensionProjects = new ArrayList<>();
		Path workTree = repository.getWorkTree().toPath().toAbsolutePath().normalize();

		ServiceSupplier<IV8ProjectManager> v8ProjectManagerSupplier = ServiceAccess.supplier(IV8ProjectManager.class,
				StorageUiPlugin.class);
		try {
			IV8ProjectManager v8ProjectManager = v8ProjectManagerSupplier.get();
			for (IProject project : ResourcesPlugin.getWorkspace().getRoot().getProjects()) {
				if (!project.isOpen() || project.getLocation() == null) {
					continue;
				}
				Path projectPath = project.getLocation().toFile().toPath().toAbsolutePath().normalize();
				if (!projectPath.startsWith(workTree)) {
					continue;
				}
				IV8Project v8Project = v8ProjectManager.getProject(project);
				if (v8Project == null) {
					continue;
				}
				Settings settings = new Settings(project.getName());
				if (settings.getAddress() == null || settings.getAddress().isBlank()) {
					continue;
				}
				if (v8Project instanceof IExtensionProject) {
					extensionProjects.add(project);
				} else {
					mainProjects.add(project);
				}
			}
		} finally {
			v8ProjectManagerSupplier.close();
		}

		List<IProject> result = new ArrayList<>(mainProjects.size() + extensionProjects.size());
		result.addAll(mainProjects);
		result.addAll(extensionProjects);
		return result;
	}

	private boolean confirmStart(String storageBranch, List<IProject> targetProjects) {
		StringBuilder projectsInfo = new StringBuilder();
		for (IProject project : targetProjects) {
			Settings settings = new Settings(project.getName());
			projectsInfo.append("• ").append(project.getName())
					.append(" (").append(settings.getAddress()).append(")\n");
		}

		String message = MessageFormat.format(
				"Запустить автоматическое обновление ветки из хранилища?\n\n"
						+ "Ветка Git: {0}\n"
						+ "Информационная база: {1}\n"
						+ "Проекты:\n{2}\n"
						+ "Будут выполнены этапы:\n"
						+ "1. Проверка, что в ИБ нет незафиксированных/захваченных изменений и БД обновлена.\n"
						+ "2. Обновление конфигурации в Конфигураторе из хранилища 1С.\n"
						+ "3. Обновление конфигурации БД (с завершением активных сеансов).\n"
						+ "4. Импорт обновлённой конфигурации из ИБ в проект EDT.\n"
						+ "5. Автоматический коммит в ветку Git «{0}».",
				Repository.shortenRefName(storageBranch),
				issueDescriptor.getInfobase().getName(),
				projectsInfo.toString());

		return MessageDialog.openConfirm(shell, "Обновление ветки из хранилища", message);
	}

	private void performUpdate(Repository repository, String storageBranch, List<IProject> targetProjects,
			IProgressMonitor monitor, Display display) throws Exception {
		int totalWork = targetProjects.size() * 100 + 15;
		monitor.beginTask("Обновление ветки из хранилища", totalWork);

		Set<String> versions = new LinkedHashSet<>();
		List<String> processedProjects = new ArrayList<>();

		ServiceSupplier<IInfobaseSynchronizationManager> syncManagerSupplier = ServiceAccess
				.supplier(IInfobaseSynchronizationManager.class, StorageUiPlugin.class);

		try {
			IInfobaseSynchronizationManager syncManager = syncManagerSupplier.get();

			for (IProject project : targetProjects) {
				checkCanceled(monitor);
				String projectName = project.getName();
				Path rootDirectory = FileUtil.createTempDirectory("ZigrUpdate").toPath();

				try {
					String version = updateSingleProject(project, projectName, rootDirectory, syncManager, monitor);
					if (version != null && !version.isBlank()) {
						versions.add(version);
					}
					processedProjects.add(projectName);
				} finally {
					try {
						FileUtil.deleteRecursivelyWithRetries(rootDirectory);
					} catch (IOException e) {
						StorageUiPlugin.logError(e.getMessage(), e);
					}
				}
			}

			checkCanceled(monitor);
			monitor.subTask("Фиксация изменений в Git...");
			String commitResultInfo;
			try (Git git = new Git(repository)) {
				Status gitStatus = git.status().call();
				if (gitStatus.isClean()) {
					commitResultInfo = "Изменений в файлах проекта не обнаружено, коммит не создавался.";
				} else {
					git.add().addFilepattern(".").call();
					git.add().setUpdate(true).addFilepattern(".").call();

					String timestamp = LocalDateTime.now().format(COMMIT_DATE_FORMAT);
					String commitMessage;
					if (versions.isEmpty()) {
						commitMessage = MessageFormat.format("Актуализация хранилища ({0})", timestamp);
					} else {
						commitMessage = MessageFormat.format("Актуализация хранилища ({0}, версия хранилища {1})",
								timestamp, String.join(", ", versions));
					}

					RevCommit commit = git.commit().setMessage(commitMessage).call();
					commitResultInfo = MessageFormat.format("Создан коммит {0}:\n{1}",
							commit.abbreviate(7).name(), commitMessage);
				}
			}
			monitor.worked(15);
			monitor.done();

			String summary = MessageFormat.format(
					"Обновление ветки из хранилища успешно завершено.\n\n"
							+ "Ветка Git: {0}\n"
							+ "Информационная база: {1}\n"
							+ "Обработанные проекты: {2}\n\n"
							+ "{3}\n\n"
							+ "Теперь вы можете вручную слить ветку «{0}» со своей рабочей веткой.",
					Repository.shortenRefName(storageBranch),
					issueDescriptor.getInfobase().getName(),
					String.join(", ", processedProjects),
					commitResultInfo);

			StorageUiPlugin.logInfo(MessageFormat.format(
					"Обновление ветки из хранилища завершено. Ветка={0}. ИБ={1}. Проекты={2}",
					Repository.shortenRefName(storageBranch),
					issueDescriptor.getInfobase().getName(),
					String.join(", ", processedProjects)));

			display.asyncExec(() -> MessageDialog.openInformation(shell, "Актуализация завершена", summary));
		} finally {
			syncManagerSupplier.close();
		}
	}

	private String updateSingleProject(IProject project, String projectName, Path rootDirectory,
			IInfobaseSynchronizationManager syncManager, IProgressMonitor monitor) throws Exception {
		monitor.subTask(MessageFormat.format("Подключение к базе {0}...", projectName));
		Designer designer = new Designer(issueDescriptor, projectName, rootDirectory);
		try {
			checkCanceled(monitor);
			designer.closeDesignerSession();
			monitor.worked(5);

			checkCanceled(monitor);
			monitor.subTask(MessageFormat.format(
					"Проверка состояния ИБ и отсутствия незафиксированных изменений ({0})...", projectName));
			if (!designer.isConfigurationSame()) {
				throw new CoreException(StorageUiPlugin.createErrorStatus(
						MessageFormat.format(
								"Проект {0}: в информационной базе конфигурация отличается от конфигурации БД "
										+ "(возможно, есть захваченные или необновлённые изменения).\n\n"
										+ "Откройте Конфигуратор 1С, приведите конфигурацию и БД в соответствие и повторите попытку.",
								projectName)));
			}
			monitor.worked(10);

			checkCanceled(monitor);
			monitor.subTask(MessageFormat.format("Обновление конфигурации из хранилища 1С ({0})...", projectName));
			String updateLog = designer.updateConfigurationFromRepository();
			String repoVersion = Designer.extractRepositoryVersion(updateLog);
			if (repoVersion == null) {
				repoVersion = designer.getLatestRepositoryVersion();
			}
			monitor.worked(25);

			checkCanceled(monitor);
			monitor.subTask(MessageFormat.format("Обновление конфигурации БД ({0})...", projectName));
			designer.updateDatabaseConfiguration();
			monitor.worked(20);

			checkCanceled(monitor);
			monitor.subTask(MessageFormat.format("Контрольная проверка конфигурации БД ({0})...", projectName));
			if (!designer.isConfigurationSame()) {
				throw new CoreException(StorageUiPlugin.createErrorStatus(
						MessageFormat.format(
								"Проект {0}: после обновления БД конфигурация всё ещё отличается от конфигурации БД.",
								projectName)));
			}
			monitor.worked(10);

			checkCanceled(monitor);
			monitor.subTask(MessageFormat.format("Импорт конфигурации из ИБ в проект EDT ({0})...", projectName));
			InfobaseSyncResolution resolution = syncManager.retrieveInfobaseChanges(
					project,
					issueDescriptor.getInfobase(),
					(proj, ib, modified, added, deleted, ibChange, conflictResolver, assist, flow, mon) ->
							conflictResolver.resolveConflict(proj, ib, modified, added, deleted, ibChange, assist, flow, mon),
					false,
					SubMonitor.convert(monitor, 25));

			if (resolution != null) {
				CompletableFuture<IStatus> conflictFuture = resolution.getConflictResolution();
				if (conflictFuture != null) {
					IStatus status = conflictFuture.get();
					if (status != null && !status.isOK()) {
						throw new CoreException(status);
					}
				}
			}

			checkCanceled(monitor);
			monitor.subTask(MessageFormat.format("Обновление ресурсов проекта {0} в EDT...", projectName));
			project.refreshLocal(IResource.DEPTH_INFINITE, SubMonitor.convert(monitor, 5));

			return repoVersion;
		} finally {
			designer.dispose();
		}
	}

	private static void checkCanceled(IProgressMonitor monitor) throws InterruptedException {
		if (monitor.isCanceled()) {
			throw new InterruptedException("Операция отменена пользователем");
		}
	}

	@Override
	public boolean isEnabled() {
		return true;
	}

	@Override
	public boolean isHandled() {
		return true;
	}

	@Override
	public void addHandlerListener(IHandlerListener handlerListener) {
	}

	@Override
	public void dispose() {
	}

	@Override
	public void removeHandlerListener(IHandlerListener handlerListener) {
	}
}
