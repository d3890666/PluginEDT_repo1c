package dev.zigr.dt.team.ui.storage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.viewers.CheckStateChangedEvent;
import org.eclipse.jface.viewers.CheckboxTreeViewer;
import org.eclipse.jface.viewers.ICheckStateListener;
import org.eclipse.jface.viewers.ITreeContentProvider;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.jface.viewers.Viewer;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionAdapter;
import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.xtext.naming.QualifiedName;

import com._1c.g5.v8.dt.core.filesystem.IQualifiedNameFilePathConverter;

public class LockObjectsSelectionDialog extends Dialog {

	public static class TreeNode {
		private String name;
		private TreeNode parent;
		private List<TreeNode> children = new ArrayList<>();
		private List<DiffEntry> diffEntries = new ArrayList<>();
		private String projectName;

		public TreeNode(String name, TreeNode parent) {
			this.name = name;
			this.parent = parent;
			if (parent != null) {
				parent.children.add(this);
			}
		}

		public String getName() {
			return name;
		}

		public TreeNode getParent() {
			return parent;
		}

		public List<TreeNode> getChildren() {
			return children;
		}

		public List<DiffEntry> getDiffEntries() {
			return diffEntries;
		}

		public void addDiffEntry(DiffEntry entry) {
			this.diffEntries.add(entry);
		}

		public String getProjectName() {
			if (projectName != null) {
				return projectName;
			}
			if (parent != null) {
				return parent.getProjectName();
			}
			return null;
		}

		public void setProjectName(String projectName) {
			this.projectName = projectName;
		}
	}

	private static final Map<String, String> MD_TYPE_RU = new HashMap<>();
	static {
		MD_TYPE_RU.put("Subsystem", "Подсистемы");
		MD_TYPE_RU.put("CommonModule", "Общие модули");
		MD_TYPE_RU.put("SessionParameter", "Параметры сеанса");
		MD_TYPE_RU.put("Role", "Роли");
		MD_TYPE_RU.put("CommonForm", "Общие формы");
		MD_TYPE_RU.put("CommonTemplate", "Общие макеты");
		MD_TYPE_RU.put("CommonPicture", "Общие картинки");
		MD_TYPE_RU.put("Interface", "Интерфейсы");
		MD_TYPE_RU.put("XDTOPackage", "XDTO-пакеты");
		MD_TYPE_RU.put("WebService", "Web-сервисы");
		MD_TYPE_RU.put("HTTPService", "HTTP-сервисы");
		MD_TYPE_RU.put("StyleItem", "Элементы стиля");
		MD_TYPE_RU.put("Style", "Стили");
		MD_TYPE_RU.put("CommonCommand", "Общие команды");
		MD_TYPE_RU.put("CommandGroup", "Группы команд");
		MD_TYPE_RU.put("DefinedType", "Определяемые типы");
		MD_TYPE_RU.put("ExchangePlan", "Планы обмена");
		MD_TYPE_RU.put("FilterCriterion", "Критерии отбора");
		MD_TYPE_RU.put("EventSubscription", "Подписки на события");
		MD_TYPE_RU.put("ScheduledJob", "Регламентные задания");
		MD_TYPE_RU.put("FunctionalOption", "Функциональные опции");
		MD_TYPE_RU.put("FunctionalOptionsParameter", "Параметры функциональных опций");
		MD_TYPE_RU.put("SettingsStorage", "Хранилища настроек");
		MD_TYPE_RU.put("Constant", "Константы");
		MD_TYPE_RU.put("Catalog", "Справочники");
		MD_TYPE_RU.put("Document", "Документы");
		MD_TYPE_RU.put("DocumentJournal", "Журналы документов");
		MD_TYPE_RU.put("DocumentNumerator", "Нумераторы");
		MD_TYPE_RU.put("Sequence", "Последовательности");
		MD_TYPE_RU.put("Report", "Отчеты");
		MD_TYPE_RU.put("DataProcessor", "Обработки");
		MD_TYPE_RU.put("InformationRegister", "Регистры сведений");
		MD_TYPE_RU.put("AccumulationRegister", "Регистры накопления");
		MD_TYPE_RU.put("ChartOfCharacteristicTypes", "Планы видов характеристик");
		MD_TYPE_RU.put("ChartOfAccounts", "Планы счетов");
		MD_TYPE_RU.put("AccountingRegister", "Регистры бухгалтерии");
		MD_TYPE_RU.put("ChartOfCalculationTypes", "Планы видов расчета");
		MD_TYPE_RU.put("CalculationRegister", "Регистры расчета");
		MD_TYPE_RU.put("BusinessProcess", "Бизнес-процессы");
		MD_TYPE_RU.put("Task", "Задачи");
		MD_TYPE_RU.put("ExternalDataSource", "Внешние источники данных");
		MD_TYPE_RU.put("IntegrationService", "Сервисы интеграции");
	}

	private static final Map<String, String> SUB_ITEM_RU = new HashMap<>();
	static {
		SUB_ITEM_RU.put("Form", "Форма");
		SUB_ITEM_RU.put("Template", "Макет");
		SUB_ITEM_RU.put("Command", "Команда");
		SUB_ITEM_RU.put("Attribute", "Реквизит");
		SUB_ITEM_RU.put("TabularSection", "Табличная часть");
		SUB_ITEM_RU.put("Dimension", "Измерение");
		SUB_ITEM_RU.put("Resource", "Ресурс");
	}

	private Map<String, List<DiffEntry>> initialDiff;
	private IQualifiedNameFilePathConverter converter;
	private CheckboxTreeViewer treeViewer;
	private List<TreeNode> rootNodes = new ArrayList<>();
	private Map<String, List<DiffEntry>> selectedDiffResult = new HashMap<>();

	public LockObjectsSelectionDialog(Shell parentShell, Map<String, List<DiffEntry>> initialDiff,
			IQualifiedNameFilePathConverter converter) {
		super(parentShell);
		this.initialDiff = initialDiff;
		this.converter = converter;
		setShellStyle(getShellStyle() | SWT.RESIZE | SWT.MAX);
		buildTreeModel();
	}

	@Override
	protected void configureShell(Shell newShell) {
		super.configureShell(newShell);
		newShell.setText("Выбор объектов для захвата в хранилище 1С");
	}

	@Override
	protected Point getInitialSize() {
		return new Point(680, 520);
	}

	private void buildTreeModel() {
		rootNodes.clear();

		boolean singleProject = (initialDiff.size() == 1);

		for (Map.Entry<String, List<DiffEntry>> projEntry : initialDiff.entrySet()) {
			String projectName = projEntry.getKey();
			List<DiffEntry> diffList = projEntry.getValue();

			TreeNode projectNode;
			if (singleProject) {
				projectNode = null;
			} else {
				projectNode = new TreeNode(projectName, null);
				projectNode.setProjectName(projectName);
				rootNodes.add(projectNode);
			}

			Map<String, TreeNode> typeGroupNodes = new HashMap<>();

			for (DiffEntry diffEntry : diffList) {
				String pathStr = diffEntry.getNewPath();
				if (pathStr.equals(DiffEntry.DEV_NULL)) {
					pathStr = diffEntry.getOldPath();
				}

				QualifiedName qName = null;
				try {
					qName = converter.getFqn(pathStr);
				} catch (Exception e) {
					// Игнорируем неметаданные
				}

				if (qName == null) {
					// Файлы, не распознанные как объект метаданных (например, .gitignore, общие файлы)
					String otherGroupName = "Прочие файлы проекта";
					TreeNode otherGroup = typeGroupNodes.computeIfAbsent(otherGroupName, k -> {
						TreeNode g = new TreeNode(k, projectNode);
						g.setProjectName(projectName);
						if (projectNode == null) {
							rootNodes.add(g);
						}
						return g;
					});
					TreeNode fileNode = new TreeNode(pathStr, otherGroup);
					fileNode.setProjectName(projectName);
					fileNode.addDiffEntry(diffEntry);
					continue;
				}

				int segCount = qName.getSegmentCount();
				String firstSeg = qName.getFirstSegment();

				if ("Configuration".equals(firstSeg)) {
					String confGroupName = "Свойства конфигурации";
					TreeNode confGroup = typeGroupNodes.computeIfAbsent(confGroupName, k -> {
						TreeNode g = new TreeNode(k, projectNode);
						g.setProjectName(projectName);
						if (projectNode == null) {
							rootNodes.add(g);
						}
						return g;
					});
					String childLabel = (segCount > 1) ? qName.skipFirst(1).toString() : "Конфигурация";
					TreeNode leaf = findOrCreateChild(confGroup, childLabel);
					leaf.setProjectName(projectName);
					leaf.addDiffEntry(diffEntry);
				} else if (segCount >= 2) {
					String typeSeg = firstSeg;
					String typeRu = MD_TYPE_RU.getOrDefault(typeSeg, typeSeg);
					TreeNode typeNode = typeGroupNodes.computeIfAbsent(typeRu, k -> {
						TreeNode g = new TreeNode(k, projectNode);
						g.setProjectName(projectName);
						if (projectNode == null) {
							rootNodes.add(g);
						}
						return g;
					});

					String objName = qName.getSegment(1);
					TreeNode objNode = findOrCreateChild(typeNode, objName);
					objNode.setProjectName(projectName);

					if (segCount >= 4) {
						String subType = qName.getSegment(2);
						String subName = qName.getSegment(3);
						String subTypeRu = SUB_ITEM_RU.getOrDefault(subType, subType);
						String subLabel = subTypeRu + ": " + subName;
						TreeNode subNode = findOrCreateChild(objNode, subLabel);
						subNode.setProjectName(projectName);
						subNode.addDiffEntry(diffEntry);
					} else {
						String label = "Объект (метаданные / модуль)";
						if (pathStr.endsWith("ManagerModule.bsl")) {
							label = "Модуль менеджера";
						} else if (pathStr.endsWith("ObjectModule.bsl")) {
							label = "Модуль объекта";
						} else if (pathStr.endsWith("RecordSetModule.bsl")) {
							label = "Модуль набора записей";
						} else if (pathStr.endsWith(".mdo")) {
							label = "Свойства объекта";
						}
						TreeNode leafNode = findOrCreateChild(objNode, label);
						leafNode.setProjectName(projectName);
						leafNode.addDiffEntry(diffEntry);
					}
				} else {
					TreeNode rootChild = findOrCreateChild(projectNode != null ? projectNode : null, qName.toString());
					if (projectNode == null && !rootNodes.contains(rootChild)) {
						rootNodes.add(rootChild);
					}
					rootChild.setProjectName(projectName);
					rootChild.addDiffEntry(diffEntry);
				}
			}
		}
	}

	private TreeNode findOrCreateChild(TreeNode parent, String name) {
		if (parent != null) {
			for (TreeNode child : parent.getChildren()) {
				if (child.getName().equals(name)) {
					return child;
				}
			}
			return new TreeNode(name, parent);
		} else {
			for (TreeNode root : rootNodes) {
				if (root.getName().equals(name)) {
					return root;
				}
			}
			TreeNode newNode = new TreeNode(name, null);
			rootNodes.add(newNode);
			return newNode;
		}
	}

	@Override
	protected Control createDialogArea(Composite parent) {
		Composite container = (Composite) super.createDialogArea(parent);
		GridLayout layout = new GridLayout(1, false);
		layout.marginHeight = 10;
		layout.marginWidth = 10;
		container.setLayout(layout);

		Label lblInfo = new Label(container, SWT.NONE);
		lblInfo.setText("Отметьте объекты, которые необходимо захватить и поместить в хранилище 1С:");
		lblInfo.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

		Composite btnBar = new Composite(container, SWT.NONE);
		GridLayout btnLayout = new GridLayout(2, false);
		btnLayout.marginWidth = 0;
		btnLayout.marginHeight = 0;
		btnBar.setLayout(btnLayout);
		btnBar.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

		Button btnSelectAll = new Button(btnBar, SWT.PUSH);
		btnSelectAll.setText("Выбрать все");
		btnSelectAll.addSelectionListener(new SelectionAdapter() {
			@Override
			public void widgetSelected(SelectionEvent e) {
				setAllChecked(true);
			}
		});

		Button btnDeselectAll = new Button(btnBar, SWT.PUSH);
		btnDeselectAll.setText("Снять все");
		btnDeselectAll.addSelectionListener(new SelectionAdapter() {
			@Override
			public void widgetSelected(SelectionEvent e) {
				setAllChecked(false);
			}
		});

		treeViewer = new CheckboxTreeViewer(container, SWT.BORDER | SWT.V_SCROLL | SWT.H_SCROLL | SWT.MULTI);
		GridData treeGd = new GridData(SWT.FILL, SWT.FILL, true, true);
		treeGd.heightHint = 380;
		treeViewer.getTree().setLayoutData(treeGd);

		treeViewer.setContentProvider(new ITreeContentProvider() {
			@Override
			public Object[] getElements(Object inputElement) {
				return rootNodes.toArray();
			}

			@Override
			public Object[] getChildren(Object parentElement) {
				if (parentElement instanceof TreeNode) {
					return ((TreeNode) parentElement).getChildren().toArray();
				}
				return new Object[0];
			}

			@Override
			public Object getParent(Object element) {
				if (element instanceof TreeNode) {
					return ((TreeNode) element).getParent();
				}
				return null;
			}

			@Override
			public boolean hasChildren(Object element) {
				if (element instanceof TreeNode) {
					return !((TreeNode) element).getChildren().isEmpty();
				}
				return false;
			}

			@Override
			public void dispose() {
			}

			@Override
			public void inputChanged(Viewer viewer, Object oldInput, Object newInput) {
			}
		});

		treeViewer.setLabelProvider(new LabelProvider() {
			@Override
			public String getText(Object element) {
				if (element instanceof TreeNode) {
					TreeNode node = (TreeNode) element;
					int childCount = getAllDiffEntries(node).size();
					if (!node.getChildren().isEmpty()) {
						return node.getName() + " (" + childCount + ")";
					}
					return node.getName();
				}
				return super.getText(element);
			}
		});

		treeViewer.addCheckStateListener(new ICheckStateListener() {
			@Override
			public void checkStateChanged(CheckStateChangedEvent event) {
				TreeNode node = (TreeNode) event.getElement();
				boolean isChecked = event.getChecked();
				// Если узел является контейнером (имеет дочерние элементы),
				// то клик по нему каскадно переключает всех детей.
				// Если это листовой узел (конкретная форма/модуль), галочка переключается ТОЛЬКО на нем,
				// и родительские объекты НЕ получают галочку автоматически!
				if (!node.getChildren().isEmpty()) {
					setNodeCheckedRecursive(node, isChecked);
				}
			}
		});

		treeViewer.setInput(rootNodes);
		treeViewer.expandAll();

		// По умолчанию все галочки = true
		setAllChecked(true);

		return container;
	}

	private void setAllChecked(boolean checked) {
		for (TreeNode root : rootNodes) {
			setNodeCheckedRecursive(root, checked);
		}
	}

	private void setNodeCheckedRecursive(TreeNode node, boolean checked) {
		treeViewer.setChecked(node, checked);
		for (TreeNode child : node.getChildren()) {
			setNodeCheckedRecursive(child, checked);
		}
	}

	private List<DiffEntry> getAllDiffEntries(TreeNode node) {
		List<DiffEntry> list = new ArrayList<>(node.getDiffEntries());
		for (TreeNode child : node.getChildren()) {
			list.addAll(getAllDiffEntries(child));
		}
		return list;
	}

	@Override
	protected void okPressed() {
		selectedDiffResult.clear();

		Set<DiffEntry> checkedDiffs = new HashSet<>();
		collectCheckedDiffs(rootNodes, checkedDiffs);

		for (Map.Entry<String, List<DiffEntry>> entry : initialDiff.entrySet()) {
			String projectName = entry.getKey();
			List<DiffEntry> filtered = new ArrayList<>();
			for (DiffEntry diff : entry.getValue()) {
				if (checkedDiffs.contains(diff)) {
					filtered.add(diff);
				}
			}
			if (!filtered.isEmpty()) {
				selectedDiffResult.put(projectName, filtered);
			}
		}

		super.okPressed();
	}

	private void collectCheckedDiffs(Collection<TreeNode> nodes, Set<DiffEntry> outSet) {
		for (TreeNode node : nodes) {
			if (treeViewer.getChecked(node)) {
				outSet.addAll(node.getDiffEntries());
			}
			collectCheckedDiffs(node.getChildren(), outSet);
		}
	}

	public Map<String, List<DiffEntry>> getSelectedDiff() {
		return selectedDiffResult;
	}
}
