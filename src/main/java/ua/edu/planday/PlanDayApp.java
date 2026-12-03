package ua.edu.planday;

import javafx.animation.FadeTransition;
import javafx.application.Application;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.ArrayList;

public class PlanDayApp extends Application {
    private final DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private Connection connection;
    private ScheduleManager manager;
    private BotRunner botRunner;
    private CustomCategoryDao customCategoryDao;
    private Scene scene;
    private BorderPane root;
    private ListView<ScheduleItem> itemsList;
    private TextField titleField;
    private TextField timeField;
    private TextField durationField;
    private Category selectedCategory = Category.STUDY;
    private String selectedCustomCategory;
    private Category filterCategory;
    private String filterCustomCategory;
    private final List<Button> categoryButtons = new ArrayList<>();
    private final List<CategoryChoice> visibleCategoryChoices = new ArrayList<>();
    private final List<String> customCategories = new ArrayList<>();
    private final List<Button> filterButtons = new ArrayList<>();
    private final List<FilterChoice> visibleFilterChoices = new ArrayList<>();
    private HBox categoryButtonsBox;
    private Button previousCategoryButton;
    private Button nextCategoryButton;
    private HBox filterButtonsBox;
    private Button previousFilterButton;
    private Button nextFilterButton;
    private TextField customCategoryField;
    private HBox customCategoryRow;
    private int categoryOffset;
    private int filterOffset;
    private TextArea noteArea;
    private Label statusLabel;
    private Label dayLabel;
    private Label countLabel;
    private Label summaryLabel;
    private Label formTitle;
    private Button saveButton;
    private Button deleteButton;
    private LocalDate selectedDate = LocalDate.now();
    private ScheduleItem selectedItem;
    private boolean ukrainian = true;
    private boolean darkTheme;

    @Override
    public void start(Stage stage) {
        try {
            connection = DatabaseConnection.getConnection();
            customCategoryDao = new CustomCategoryDao(connection);
            customCategoryDao.prepareTable();
            loadCustomCategories();
            manager = new ScheduleManager(new ScheduleItemDao(connection));
            botRunner = new BotRunner();
            botRunner.start(manager, customCategoryDao);
            buildInterface();
            scene = new Scene(root, 1180, 720);
            scene.getStylesheets().add(getClass().getResource("/styles/app.css").toExternalForm());
            applyTheme();
            stage.setTitle("PlanDay");
            stage.setMinWidth(960);
            stage.setMinHeight(620);
            stage.setScene(scene);
            stage.show();
        } catch (SQLException exception) {
            showConnectionError(stage);
        }
    }

    @Override
    public void stop() throws SQLException {
        if (botRunner != null) {
            botRunner.close();
        }
        if (connection != null) {
            connection.close();
        }
    }

    private void showConnectionError(Stage stage) {
        VBox box = new VBox(14);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(40));
        Label title = new Label("PlanDay");
        title.getStyleClass().add("error-logo");
        Label message = new Label("Не вдалося підключитися до PostgreSQL.\nПеревірте базу plan_day і змінні середовища.");
        message.getStyleClass().add("connection-message");
        message.setWrapText(true);
        box.getChildren().addAll(title, message);
        Scene errorScene = new Scene(box, 520, 280);
        errorScene.getStylesheets().add(getClass().getResource("/styles/app.css").toExternalForm());
        stage.setTitle("PlanDay");
        stage.setScene(errorScene);
        stage.show();
    }

    private void buildInterface() {
        root = new BorderPane();
        root.getStyleClass().add("app-root");
        root.setTop(createHeader());
        root.setBottom(createStatusBar());
        root.setCenter(createContent());
    }

    private HBox createHeader() {
        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(18, 28, 18, 28));
        header.getStyleClass().add("header");

        HBox logo = new HBox(icon("calendar"));
        logo.setAlignment(Pos.CENTER);
        logo.getStyleClass().add("logo-box");
        VBox titles = new VBox(2);
        Label appName = new Label("PlanDay");
        appName.getStyleClass().add("app-name");
        Label subtitle = new Label(text("Ваш особистий розклад", "Your personal schedule"));
        subtitle.getStyleClass().add("subtitle");
        titles.getChildren().addAll(appName, subtitle);

        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        HBox languageSwitch = createLanguageSwitch();
        Button themeButton = iconButton(darkTheme ? "sun" : "moon", this::toggleTheme);
        themeButton.getStyleClass().add("top-button");
        header.getChildren().addAll(logo, titles, space, languageSwitch, themeButton);
        return header;
    }

    private HBox createLanguageSwitch() {
        HBox languageSwitch = new HBox(2);
        languageSwitch.getStyleClass().add("language-switch");
        Button ua = new Button("UA");
        Button en = new Button("EN");
        ua.getStyleClass().add("language-choice");
        en.getStyleClass().add("language-choice");
        if (ukrainian) {
            ua.getStyleClass().add("active-language");
        } else {
            en.getStyleClass().add("active-language");
        }
        ua.setOnAction(event -> setLanguage(true));
        en.setOnAction(event -> setLanguage(false));
        languageSwitch.getChildren().addAll(ua, en);
        return languageSwitch;
    }

    private VBox createContent() {
        VBox content = new VBox(18);
        content.setPadding(new Insets(22, 28, 20, 28));
        content.getStyleClass().add("content");
        VBox.setVgrow(content, Priority.ALWAYS);
        content.getChildren().addAll(createDateBar(), createWorkspace());
        return content;
    }

    private HBox createDateBar() {
        HBox bar = new HBox(10);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("date-bar");
        Button previous = iconButton("chevron-left", this::previousDay);
        Button next = iconButton("chevron-right", this::nextDay);
        dayLabel = new Label();
        dayLabel.getStyleClass().add("selected-date");
        updateDateLabel();
        Button today = new Button(text("Сьогодні", "Today"));
        today.getStyleClass().add("secondary-button");
        today.setOnAction(event -> {
            selectedDate = LocalDate.now();
            clearForm();
            refreshItems();
        });
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        summaryLabel = new Label();
        summaryLabel.getStyleClass().add("summary-label");
        bar.getChildren().addAll(previous, dayLabel, next, today, space, summaryLabel);
        return bar;
    }

    private HBox createWorkspace() {
        HBox workspace = new HBox(18);
        VBox.setVgrow(workspace, Priority.ALWAYS);
        HBox.setHgrow(workspace, Priority.ALWAYS);

        VBox listPanel = new VBox(12);
        listPanel.getStyleClass().add("panel");
        HBox.setHgrow(listPanel, Priority.ALWAYS);
        VBox.setVgrow(listPanel, Priority.ALWAYS);
        HBox listHeader = new HBox();
        listHeader.setAlignment(Pos.CENTER_LEFT);
        Label listTitle = new Label(text("Розклад на день", "Day schedule"));
        listTitle.getStyleClass().add("panel-title");
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        countLabel = new Label();
        countLabel.getStyleClass().add("count-label");
        itemsList = new ListView<>();
        itemsList.getStyleClass().add("schedule-list");
        itemsList.setPlaceholder(createEmptyState());
        itemsList.setCellFactory(list -> new ScheduleCell());
        itemsList.getSelectionModel().selectedItemProperty().addListener((value, oldItem, item) -> {
            if (item != null) {
                loadItem(item);
            }
        });
        VBox.setVgrow(itemsList, Priority.ALWAYS);
        listHeader.getChildren().addAll(listTitle, space, countLabel);
        VBox listControls = new VBox(8, listHeader, createFilterPicker());
        listPanel.getChildren().addAll(listControls, itemsList);

        VBox formPanel = createForm();
        workspace.getChildren().addAll(listPanel, formPanel);
        refreshItems();
        return workspace;
    }

    private VBox createEmptyState() {
        VBox empty = new VBox(10);
        empty.setAlignment(Pos.CENTER);
        empty.getStyleClass().add("empty-state");
        HBox emptyIcon = new HBox(icon("calendar"));
        emptyIcon.setAlignment(Pos.CENTER);
        emptyIcon.setMinSize(48, 48);
        emptyIcon.setPrefSize(48, 48);
        emptyIcon.setMaxSize(48, 48);
        emptyIcon.getStyleClass().add("empty-icon");
        Label title = new Label(text("Планів на цей день немає", "No plans for this day"));
        title.getStyleClass().add("empty-title");
        Label subtitle = new Label(text("Додайте першу справу справа", "Add your first item on the right"));
        subtitle.getStyleClass().add("empty-subtitle");
        empty.getChildren().addAll(emptyIcon, title, subtitle);
        return empty;
    }

    private VBox createForm() {
        VBox form = new VBox(11);
        form.setPrefWidth(355);
        form.getStyleClass().addAll("panel", "form-panel");
        formTitle = new Label(text("Нова справа", "New item"));
        formTitle.getStyleClass().add("panel-title");

        titleField = field(text("Назва справи", "Task title"));
        timeField = field(text("Час, наприклад 10:30", "Time, for example 10:30"));
        durationField = field(text("Тривалість у хвилинах", "Duration in minutes"));
        durationField.setText("60");
        noteArea = new TextArea();
        noteArea.setPromptText(text("Примітка (необов'язково)", "Note (optional)"));
        noteArea.setPrefRowCount(3);
        noteArea.getStyleClass().add("note-area");

        customCategoryField = field(text("Наприклад, Університет", "For example, University"));
        Button addCustomButton = new Button(text("Додати", "Add"));
        addCustomButton.getStyleClass().add("small-primary-button");
        addCustomButton.setOnAction(event -> addCustomCategory());
        customCategoryRow = new HBox(7, customCategoryField, addCustomButton);
        customCategoryRow.getStyleClass().add("custom-category-row");
        HBox.setHgrow(customCategoryField, Priority.ALWAYS);
        customCategoryRow.setVisible(false);
        customCategoryRow.setManaged(false);

        HBox buttons = new HBox(10);
        buttons.setAlignment(Pos.CENTER_LEFT);
        saveButton = textButton(text("Додати справу", "Add item"), "plus", this::saveItem);
        saveButton.getStyleClass().add("primary-button");
        Button clearButton = textButton("", "reset", this::clearForm);
        clearButton.getStyleClass().add("secondary-button");
        deleteButton = textButton("", "trash", this::deleteItem);
        deleteButton.getStyleClass().add("danger-button");
        deleteButton.setDisable(true);
        buttons.getChildren().addAll(saveButton, clearButton, deleteButton);

        form.getChildren().addAll(formTitle, fieldLabel(text("Назва", "Title")), titleField,
                fieldLabel(text("Час початку", "Start time")), timeField,
                fieldLabel(text("Тривалість", "Duration")), durationField,
                fieldLabel(text("Категорія", "Category")), createCategoryPicker(),
                customCategoryRow,
                fieldLabel(text("Примітка", "Note")), noteArea, buttons);
        return form;
    }

    private HBox createCategoryPicker() {
        HBox picker = new HBox(5);
        picker.setAlignment(Pos.CENTER_LEFT);
        picker.getStyleClass().add("category-picker");
        previousCategoryButton = iconButton("chevron-left", () -> moveCategoryPage(-1));
        previousCategoryButton.getStyleClass().add("category-nav");
        categoryButtonsBox = new HBox(5);
        nextCategoryButton = iconButton("chevron-right", () -> moveCategoryPage(1));
        nextCategoryButton.getStyleClass().add("category-nav");
        Button addButton = iconButton("plus", this::showCustomCategoryRow);
        addButton.getStyleClass().add("category-add");
        picker.getChildren().addAll(previousCategoryButton, categoryButtonsBox, nextCategoryButton, addButton);
        renderCategoryButtons();
        return picker;
    }

    private HBox createFilterPicker() {
        HBox picker = new HBox(5);
        picker.setAlignment(Pos.CENTER_LEFT);
        picker.getStyleClass().add("filter-picker");
        previousFilterButton = iconButton("chevron-left", () -> moveFilterPage(-1));
        previousFilterButton.getStyleClass().add("filter-nav");
        filterButtonsBox = new HBox(5);
        nextFilterButton = iconButton("chevron-right", () -> moveFilterPage(1));
        nextFilterButton.getStyleClass().add("filter-nav");
        picker.getChildren().addAll(previousFilterButton, filterButtonsBox, nextFilterButton);
        renderFilterButtons();
        return picker;
    }

    private void renderFilterButtons() {
        if (filterButtonsBox == null) {
            return;
        }
        filterButtonsBox.getChildren().clear();
        filterButtons.clear();
        visibleFilterChoices.clear();

        List<FilterChoice> choices = new ArrayList<>();
        choices.add(new FilterChoice(null, null, text("Всі", "All")));
        choices.add(new FilterChoice(Category.STUDY, null, categoryShortName(Category.STUDY)));
        choices.add(new FilterChoice(Category.WORK, null, categoryShortName(Category.WORK)));
        choices.add(new FilterChoice(Category.SPORT, null, categoryShortName(Category.SPORT)));
        choices.add(new FilterChoice(Category.REST, null, categoryShortName(Category.REST)));
        choices.add(new FilterChoice(Category.OTHER, null, categoryShortName(Category.OTHER)));
        for (String customCategory : customCategories) {
            choices.add(new FilterChoice(Category.CUSTOM, customCategory, shortCustomName(customCategory)));
        }

        boolean hasMorePages = choices.size() > 6;
        int lastOffset = Math.max(0, choices.size() - 6);
        filterOffset = Math.min(filterOffset, lastOffset);
        int end = Math.min(filterOffset + 6, choices.size());
        for (int index = filterOffset; index < end; index++) {
            FilterChoice choice = choices.get(index);
            Button button = new Button(choice.label());
            button.getStyleClass().add("filter-choice");
            button.setOnAction(event -> {
                filterCategory = choice.category();
                filterCustomCategory = choice.customName();
                updateFilterButtons();
                refreshItems();
            });
            filterButtons.add(button);
            visibleFilterChoices.add(choice);
            filterButtonsBox.getChildren().add(button);
        }
        boolean canGoBack = hasMorePages && filterOffset > 0;
        boolean canGoNext = hasMorePages && filterOffset < lastOffset;
        previousFilterButton.setVisible(canGoBack);
        previousFilterButton.setManaged(canGoBack);
        nextFilterButton.setVisible(canGoNext);
        nextFilterButton.setManaged(canGoNext);
        previousFilterButton.setDisable(filterOffset == 0);
        nextFilterButton.setDisable(filterOffset >= lastOffset);
        updateFilterButtons();
    }

    private void moveFilterPage(int direction) {
        filterOffset += direction * 6;
        if (filterOffset < 0) {
            filterOffset = 0;
        }
        renderFilterButtons();
    }

    private HBox createStatusBar() {
        HBox bar = new HBox();
        bar.setPadding(new Insets(11, 28, 11, 28));
        bar.getStyleClass().add("status-bar");
        statusLabel = new Label(text("Готово до роботи", "Ready"));
        statusLabel.getStyleClass().add("status-label");
        bar.getChildren().add(statusLabel);
        return bar;
    }

    private void refreshItems() {
        updateDateLabel();
        try {
            List<ScheduleItem> items = manager.getItemsForDate(selectedDate);
            if (filterCategory != null) {
                items = items.stream()
                        .filter(item -> item.getCategory() == filterCategory
                                && (filterCustomCategory == null
                                || filterCustomCategory.equals(item.getCustomCategory())))
                        .toList();
            }
            itemsList.setItems(FXCollections.observableArrayList(items));
            countLabel.setText(items.size() + " " + text("записів", "items"));
            int minutes = items.stream().mapToInt(ScheduleItem::getDurationMinutes).sum();
            summaryLabel.setText(summaryText(items.size(), minutes));
            setStatus(text("Розклад оновлено", "Schedule updated"), false);
        } catch (SQLException exception) {
            setStatus(text("Помилка читання бази даних", "Database read error"), true);
        }
    }

    private void saveItem() {
        try {
            LocalTime time = LocalTime.parse(timeField.getText().trim());
            int duration = Integer.parseInt(durationField.getText().trim());
            if (selectedItem == null) {
                manager.addItem(titleField.getText(), selectedDate, time, duration, selectedCategory,
                        selectedCustomCategory, noteArea.getText());
                setStatus(text("Справу додано", "Item added"), false);
            } else {
                manager.updateItem(selectedItem.getId(), titleField.getText(), selectedDate, time, duration,
                        selectedCategory, selectedCustomCategory, noteArea.getText());
                setStatus(text("Справу змінено", "Item updated"), false);
            }
            clearForm();
            refreshItems();
        } catch (DateTimeParseException exception) {
            setStatus(text("Введіть час у форматі 10:30", "Enter time in format 10:30"), true);
        } catch (NumberFormatException exception) {
            setStatus(text("Тривалість має бути числом", "Duration must be a number"), true);
        } catch (IllegalArgumentException exception) {
            setStatus(exception.getMessage(), true);
        } catch (SQLException exception) {
            setStatus(text("Не вдалося зберегти запис", "Could not save item"), true);
        }
    }

    private void deleteItem() {
        if (selectedItem == null) {
            return;
        }
        try {
            manager.deleteItem(selectedItem.getId());
            setStatus(text("Справу видалено", "Item deleted"), false);
            clearForm();
            refreshItems();
        } catch (SQLException exception) {
            setStatus(text("Не вдалося видалити запис", "Could not delete item"), true);
        }
    }

    private void loadItem(ScheduleItem item) {
        selectedItem = item;
        titleField.setText(item.getTitle());
        timeField.setText(item.getStartTime().toString());
        durationField.setText(String.valueOf(item.getDurationMinutes()));
        selectedCategory = item.getCategory();
        selectedCustomCategory = item.getCustomCategory();
        renderCategoryButtons();
        noteArea.setText(item.getNote() == null ? "" : item.getNote());
        formTitle.setText(text("Редагування справи", "Edit item"));
        saveButton.setText(text("Зберегти зміни", "Save changes"));
        deleteButton.setDisable(false);
    }

    private void clearForm() {
        selectedItem = null;
        if (itemsList != null) {
            itemsList.getSelectionModel().clearSelection();
        }
        titleField.clear();
        timeField.clear();
        durationField.setText("60");
        selectedCategory = Category.STUDY;
        selectedCustomCategory = null;
        renderCategoryButtons();
        noteArea.clear();
        formTitle.setText(text("Нова справа", "New item"));
        saveButton.setText(text("Додати справу", "Add item"));
        deleteButton.setDisable(true);
    }

    private void previousDay() {
        selectedDate = selectedDate.minusDays(1);
        clearForm();
        refreshItems();
    }

    private void nextDay() {
        selectedDate = selectedDate.plusDays(1);
        clearForm();
        refreshItems();
    }

    private void setLanguage(boolean value) {
        if (ukrainian == value) {
            return;
        }
        ukrainian = value;
        buildInterface();
        scene.setRoot(root);
        applyTheme();
        FadeTransition fade = new FadeTransition(Duration.millis(160), root);
        fade.setFromValue(0.86);
        fade.setToValue(1);
        fade.play();
    }

    private void toggleTheme() {
        darkTheme = !darkTheme;
        applyTheme();
    }

    private void applyTheme() {
        if (root != null) {
            root.getStyleClass().remove("dark");
            if (darkTheme) {
                root.getStyleClass().add("dark");
            }
        }
    }

    private void updateDateLabel() {
        if (dayLabel != null) {
            dayLabel.setText(dayName(selectedDate.getDayOfWeek()) + ", " + selectedDate.format(dateFormat));
        }
    }

    private String dayName(DayOfWeek day) {
        return switch (day) {
            case MONDAY -> text("Понеділок", "Monday");
            case TUESDAY -> text("Вівторок", "Tuesday");
            case WEDNESDAY -> text("Середа", "Wednesday");
            case THURSDAY -> text("Четвер", "Thursday");
            case FRIDAY -> text("П'ятниця", "Friday");
            case SATURDAY -> text("Субота", "Saturday");
            case SUNDAY -> text("Неділя", "Sunday");
        };
    }

    private String categoryName(Category category, String customCategory) {
        if (category == Category.CUSTOM && customCategory != null) {
            return customCategory;
        }
        return switch (category) {
            case STUDY -> text("Навчання", "Study");
            case WORK -> text("Робота", "Work");
            case SPORT -> text("Спорт", "Sport");
            case REST -> text("Відпочинок", "Rest");
            case OTHER -> text("Інше", "Other");
            case CUSTOM -> text("Власна", "Custom");
        };
    }

    private String categoryShortName(Category category) {
        return switch (category) {
            case STUDY -> text("Навч.", "Study");
            case WORK -> text("Робота", "Work");
            case SPORT -> text("Спорт", "Sport");
            case REST -> text("Відп.", "Rest");
            case OTHER -> text("Інше", "Other");
            case CUSTOM -> text("Власна", "Custom");
        };
    }

    private void loadCustomCategories() throws SQLException {
        customCategories.clear();
        customCategories.addAll(customCategoryDao.findAll());
    }

    private void renderCategoryButtons() {
        if (categoryButtonsBox == null) {
            return;
        }
        categoryButtonsBox.getChildren().clear();
        categoryButtons.clear();
        visibleCategoryChoices.clear();

        List<CategoryChoice> allChoices = new ArrayList<>();
        allChoices.add(new CategoryChoice(Category.STUDY, null, categoryShortName(Category.STUDY)));
        allChoices.add(new CategoryChoice(Category.WORK, null, categoryShortName(Category.WORK)));
        allChoices.add(new CategoryChoice(Category.SPORT, null, categoryShortName(Category.SPORT)));
        allChoices.add(new CategoryChoice(Category.REST, null, categoryShortName(Category.REST)));
        allChoices.add(new CategoryChoice(Category.OTHER, null, categoryShortName(Category.OTHER)));
        for (String customCategory : customCategories) {
            allChoices.add(new CategoryChoice(Category.CUSTOM, customCategory, shortCustomName(customCategory)));
        }

        boolean hasMorePages = allChoices.size() > 4;
        int lastOffset = Math.max(0, allChoices.size() - 4);
        categoryOffset = Math.min(categoryOffset, lastOffset);
        int end = Math.min(categoryOffset + 4, allChoices.size());
        for (int index = categoryOffset; index < end; index++) {
            CategoryChoice choice = allChoices.get(index);
            Button button = new Button(choice.label());
            button.getStyleClass().add("category-choice");
            button.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(button, Priority.ALWAYS);
            button.setOnAction(event -> {
                selectedCategory = choice.category();
                selectedCustomCategory = choice.customName();
                updateCategoryButtons();
            });
            categoryButtons.add(button);
            visibleCategoryChoices.add(choice);
            categoryButtonsBox.getChildren().add(button);
        }
        if (previousCategoryButton != null) {
            boolean canGoBack = hasMorePages && categoryOffset > 0;
            boolean canGoNext = hasMorePages && categoryOffset < lastOffset;
            previousCategoryButton.setVisible(canGoBack);
            previousCategoryButton.setManaged(canGoBack);
            nextCategoryButton.setVisible(canGoNext);
            nextCategoryButton.setManaged(canGoNext);
            previousCategoryButton.setDisable(categoryOffset == 0);
            nextCategoryButton.setDisable(categoryOffset >= lastOffset);
        }
        updateCategoryButtons();
    }

    private void moveCategoryPage(int direction) {
        categoryOffset += direction * 4;
        if (categoryOffset < 0) {
            categoryOffset = 0;
        }
        renderCategoryButtons();
    }

    private void updateCategoryButtons() {
        for (int index = 0; index < categoryButtons.size(); index++) {
            Button button = categoryButtons.get(index);
            CategoryChoice choice = visibleCategoryChoices.get(index);
            button.getStyleClass().remove("selected-category");
            if (choice.category() == selectedCategory
                    && (choice.customName() == null ? selectedCustomCategory == null
                    : choice.customName().equals(selectedCustomCategory))) {
                button.getStyleClass().add("selected-category");
            }
        }
    }

    private void showCustomCategoryRow() {
        customCategoryRow.setVisible(true);
        customCategoryRow.setManaged(true);
        customCategoryField.requestFocus();
    }

    private void addCustomCategory() {
        String name = customCategoryField.getText().trim();
        if (name.isBlank()) {
            setStatus(text("Введіть назву категорії", "Enter category name"), true);
            return;
        }
        if (name.length() > 50) {
            setStatus(text("Назва до 50 символів", "Name must have up to 50 characters"), true);
            return;
        }
        try {
            if (!customCategoryDao.add(name)) {
                setStatus(text("Така категорія вже є", "This category already exists"), true);
                return;
            }
            loadCustomCategories();
            selectedCategory = Category.CUSTOM;
            selectedCustomCategory = name;
            categoryOffset = Math.max(0, 5 + customCategories.size() - 4);
            filterOffset = Math.max(0, 6 + customCategories.size() - 6);
            customCategoryField.clear();
            customCategoryRow.setVisible(false);
            customCategoryRow.setManaged(false);
            renderCategoryButtons();
            renderFilterButtons();
            setStatus(text("Категорію додано", "Category added"), false);
        } catch (SQLException exception) {
            setStatus(text("Не вдалося зберегти категорію", "Could not save category"), true);
        }
    }

    private String shortCustomName(String name) {
        return name.length() > 10 ? name.substring(0, 9) + "…" : name;
    }

    private static class CategoryChoice {
        private final Category category;
        private final String customName;
        private final String label;

        private CategoryChoice(Category category, String customName, String label) {
            this.category = category;
            this.customName = customName;
            this.label = label;
        }

        private Category category() {
            return category;
        }

        private String customName() {
            return customName;
        }

        private String label() {
            return label;
        }
    }

    private static class FilterChoice {
        private final Category category;
        private final String customName;
        private final String label;

        private FilterChoice(Category category, String customName, String label) {
            this.category = category;
            this.customName = customName;
            this.label = label;
        }

        private Category category() {
            return category;
        }

        private String customName() {
            return customName;
        }

        private String label() {
            return label;
        }
    }

    private void updateFilterButtons() {
        for (int index = 0; index < filterButtons.size(); index++) {
            Button button = filterButtons.get(index);
            FilterChoice choice = visibleFilterChoices.get(index);
            button.getStyleClass().remove("selected-filter");
            if (choice.category() == filterCategory
                    && (choice.customName() == null ? filterCustomCategory == null
                    : choice.customName().equals(filterCustomCategory))) {
                button.getStyleClass().add("selected-filter");
            }
        }
    }

    private String summaryText(int count, int minutes) {
        int hours = minutes / 60;
        int rest = minutes % 60;
        String time = rest == 0 ? hours + text(" год", " h")
                : hours + text(" год ", " h ") + rest + text(" хв", " min");
        return count + " " + text("справ", "tasks") + "  •  " + time;
    }

    private String text(String ua, String en) {
        return ukrainian ? ua : en;
    }

    private TextField field(String hint) {
        TextField field = new TextField();
        field.setPromptText(hint);
        field.getStyleClass().add("text-field");
        return field;
    }

    private Label fieldLabel(String value) {
        Label label = new Label(value);
        label.getStyleClass().add("field-label");
        return label;
    }

    private Button iconButton(String iconName, Runnable action) {
        Button button = new Button();
        button.setGraphic(icon(iconName));
        button.getStyleClass().add("icon-button");
        button.setOnAction(event -> action.run());
        return button;
    }

    private Button textButton(String value, String iconName, Runnable action) {
        Button button = new Button(value);
        button.setGraphic(icon(iconName));
        button.setOnAction(event -> action.run());
        return button;
    }

    private SVGPath icon(String name) {
        SVGPath path = new SVGPath();
        path.setContent(switch (name) {
            case "calendar" -> "M5 3h2v2h10V3h2v2h3v16H2V5h3zm-1 6v10h16V9H4zm3 3h3v3H7v-3zm5 0h3v3h-3v-3z";
            case "plus" -> "M11 4h2v7h7v2h-7v7h-2v-7H4v-2h7z";
            case "trash" -> "M8 4h8l1 2h4v2H3V6h4l1-2zm-3 6h14l-1 11H6L5 10zm4 2v7h2v-7H9zm4 0v7h2v-7h-2z";
            case "reset" -> "M12 4a8 8 0 1 1-7.6 10.5l1.9-.6A6 6 0 1 0 12 6V2l4 3-4 3V4z";
            case "chevron-left" -> "M15 5 8 12l7 7-1.5 1.5L5 12l8.5-8.5z";
            case "chevron-right" -> "M9 5 16 12l-7 7 1.5 1.5L19 12l-8.5-8.5z";
            case "moon" -> "M14.5 3.5A8.5 8.5 0 1 0 20.5 15a7 7 0 1 1-6-11.5z";
            case "sun" -> "M12 7a5 5 0 1 1 0 10 5 5 0 0 1 0-10zm-1-5h2v3h-2V2zm0 17h2v3h-2v-3zM2 11h3v2H2v-2zm17 0h3v2h-3v-2zM4.2 5.6l1.4-1.4 2.1 2.1-1.4 1.4-2.1-2.1zm12 12 1.4-1.4 2.1 2.1-1.4 1.4-2.1-2.1zm1.4-13.4L19 5.6l-2.1 2.1-1.4-1.4 2.1-2.1zm-12 12L7 17.6l-2.1 2.1-1.4-1.4 2.1-2.1z";
            case "language" -> "M3 5h10v2H9.5c-.3 1.6-1 3.1-2 4.4.9.7 1.9 1.3 3 1.8l-.8 1.8c-1.2-.5-2.3-1.2-3.3-2.1-1 .9-2.2 1.6-3.4 2.1L2.2 13c1.1-.5 2.1-1.1 3-1.8C4.4 10.1 3.8 8.6 3.5 7H3V5zm13 0h2l4 14h-2.1l-.8-3h-4.3l-.8 3h-2.1L16 5zm-.7 9h3.3L17 8.2 15.3 14z";
            default -> "M3 3h18v18H3z";
        });
        path.getStyleClass().add("svg-icon");
        return path;
    }

    private void setStatus(String message, boolean error) {
        statusLabel.setText(message);
        statusLabel.getStyleClass().remove("error-status");
        if (error) {
            statusLabel.getStyleClass().add("error-status");
        }
    }

    private class ScheduleCell extends ListCell<ScheduleItem> {
        @Override
        protected void updateItem(ScheduleItem item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                return;
            }
            VBox card = new VBox(6);
            card.getStyleClass().add("schedule-card");
            HBox first = new HBox(10);
            first.setAlignment(Pos.CENTER_LEFT);
            Label time = new Label(item.getStartTime() + " - " + item.getEndTime());
            time.getStyleClass().add("item-time");
            Label category = new Label(categoryName(item.getCategory(), item.getCustomCategory()));
            category.getStyleClass().add("category-tag");
            Region space = new Region();
            HBox.setHgrow(space, Priority.ALWAYS);
            first.getChildren().addAll(time, space, category);
            Label title = new Label(item.getTitle());
            title.getStyleClass().add("item-title");
            Label note = new Label(item.getNote() == null || item.getNote().isBlank() ? "" : item.getNote());
            note.getStyleClass().add("item-note");
            note.setWrapText(true);
            card.getChildren().addAll(first, title, note);
            setGraphic(card);
        }
    }
}
