package ua.edu.planday;

import org.telegram.telegrambots.client.okhttp.OkHttpTelegramClient;
import org.telegram.telegrambots.longpolling.util.LongPollingSingleThreadUpdateConsumer;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.ParseMode;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessage;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.generics.TelegramClient;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class PlanDayBot implements LongPollingSingleThreadUpdateConsumer {
    private final DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern("dd.MM");
    private final TelegramClient client;
    private final ScheduleManager manager;
    private final CustomCategoryDao customCategoryDao;
    private final Set<Long> allowedChatIds;
    private final Set<Long> waitingForItem = new HashSet<>();
    private final Set<Long> waitingForEdit = new HashSet<>();
    private final Set<Long> waitingForCategory = new HashSet<>();
    private final Set<Long> waitingForSearch = new HashSet<>();
    private final Set<Long> waitingForReminder = new HashSet<>();
    private final Set<Long> reminderForEdit = new HashSet<>();
    private final Set<Long> categoryForItem = new HashSet<>();
    private final Map<Long, Category> selectedCategories = new HashMap<>();
    private final Map<Long, String> selectedCustomCategories = new HashMap<>();
    private final Map<Long, Long> selectedForDelete = new HashMap<>();
    private final Map<Long, Long> selectedForEdit = new HashMap<>();
    private final Map<Long, DraftItem> drafts = new HashMap<>();
    private final Map<Long, Integer> menuMessageIds = new HashMap<>();
    private final Map<String, ScheduledFuture<?>> scheduledReminders = new HashMap<>();
    private final ScheduledExecutorService reminderExecutor = Executors.newSingleThreadScheduledExecutor();

    public PlanDayBot(String token, ScheduleManager manager, CustomCategoryDao customCategoryDao,
                      Set<Long> allowedChatIds) {
        client = new OkHttpTelegramClient(token);
        this.manager = manager;
        this.customCategoryDao = customCategoryDao;
        this.allowedChatIds = allowedChatIds;
    }

    @Override
    public void consume(Update update) {
        try {
            if (update.hasCallbackQuery()) {
                handleButton(update);
            } else if (update.hasMessage() && update.getMessage().hasText()) {
                Message message = update.getMessage();
                handleMessage(message.getChatId(), message.getText());
                if (!message.getText().equals("/start")) {
                    deleteUserMessage(message);
                }
            }
        } catch (TelegramApiException | SQLException exception) {
            System.out.println("Помилка Telegram: " + exception.getMessage());
        }
    }

    private void handleButton(Update update) throws TelegramApiException, SQLException {
        long chatId = update.getCallbackQuery().getMessage().getChatId();
        client.execute(AnswerCallbackQuery.builder().callbackQueryId(update.getCallbackQuery().getId()).build());
        if (!allowedChatIds.contains(chatId)) {
            send(chatId, "Доступ до бота закрито.", null);
            return;
        }

        String action = update.getCallbackQuery().getData();
        int messageId = update.getCallbackQuery().getMessage().getMessageId();
        menuMessageIds.put(chatId, messageId);
        if (action.equals("today")) {
            editMessage(chatId, messageId, getItemsForDay(LocalDate.now()), resultKeyboard());
        } else if (action.equals("week")) {
            editMessage(chatId, messageId, getItemsForWeek(), resultKeyboard());
        } else if (action.equals("delete")) {
            showDeleteItems(chatId, messageId);
        } else if (action.startsWith("delete:")) {
            chooseItemForDelete(chatId, messageId, Long.parseLong(action.substring(7)));
        } else if (action.startsWith("confirmdelete:")) {
            deleteSelectedItem(chatId, messageId, Long.parseLong(action.substring(14)));
        } else if (action.equals("edit")) {
            showEditItems(chatId, messageId);
        } else if (action.startsWith("edit:")) {
            chooseItemForEdit(chatId, messageId, Long.parseLong(action.substring(5)));
        } else if (action.equals("search")) {
            clearBotState(chatId);
            waitingForSearch.add(chatId);
            editMessage(chatId, messageId, "<b>🔍 Пошук справ</b>\n\nНадішліть дату або дату й час:\n"
                    + "<code>2026-12-11</code>\n<code>2026-12-11; 14:30</code>", cancelKeyboard());
        } else if (action.equals("add")) {
            clearBotState(chatId);
            editMessage(chatId, messageId, "<b>➕ Додати справу</b>\n\nСпочатку оберіть категорію:", categoryKeyboard());
        } else if (action.equals("skipreminder")) {
            saveDraft(chatId, messageId, 0);
        } else if (action.equals("reminderoff")) {
            saveDraft(chatId, messageId, 0);
        } else if (action.equals("reminderkeep")) {
            DraftItem draft = drafts.get(chatId);
            if (draft != null) {
                saveDraft(chatId, messageId, draft.reminderMinutes);
            }
        } else if (action.equals("categories")) {
            editMessage(chatId, messageId, getCategories(), categoryListKeyboard());
        } else if (action.equals("newcategory") || action.equals("newcategoryitem")) {
            waitingForItem.remove(chatId);
            waitingForEdit.remove(chatId);
            selectedCategories.remove(chatId);
            selectedCustomCategories.remove(chatId);
            selectedForDelete.remove(chatId);
            if (action.equals("newcategory")) {
                selectedForEdit.remove(chatId);
            }
            if (action.equals("newcategoryitem")) {
                categoryForItem.add(chatId);
            } else {
                categoryForItem.remove(chatId);
            }
            waitingForCategory.add(chatId);
            editMessage(chatId, messageId, "<b>➕ Нова категорія</b>\n\nНадішліть її назву одним повідомленням.\nНаприклад: <code>Університет</code>", cancelKeyboard());
        } else if (action.equals("help")) {
            editMessage(chatId, messageId, helpText(), resultKeyboard());
        } else if (action.startsWith("category:")) {
            Category category = Category.valueOf(action.substring(9));
            selectCategory(chatId, messageId, category, null);
        } else if (action.startsWith("custom:")) {
            int index = Integer.parseInt(action.substring(7));
            List<String> customCategories = customCategoryDao.findAll();
            if (index >= 0 && index < customCategories.size()) {
                selectCategory(chatId, messageId, Category.CUSTOM, customCategories.get(index));
            }
        } else if (action.equals("menu")) {
            clearBotState(chatId);
            showMenu(chatId);
        } else if (action.equals("cancel")) {
            clearBotState(chatId);
            editMessage(chatId, messageId, "<b>Скасовано.</b>\n\nОберіть наступну дію.", menuKeyboard());
        }
    }

    private void handleMessage(long chatId, String text) throws TelegramApiException, SQLException {
        if (!allowedChatIds.contains(chatId)) {
            send(chatId, "Доступ до бота закрито.", null);
            return;
        }
        if (text.equals("/start")) {
            clearBotState(chatId);
            showMenu(chatId);
            return;
        }
        if (text.equals("/help")) {
            updateLastMessage(chatId, helpText(), resultKeyboard());
            return;
        }
        if (waitingForSearch.contains(chatId)) {
            searchItems(chatId, text);
            return;
        }
        if (waitingForCategory.contains(chatId)) {
            addCustomCategory(chatId, text);
            return;
        }
        if (waitingForItem.contains(chatId)) {
            addItem(chatId, text);
            return;
        }
        if (waitingForReminder.contains(chatId)) {
            saveReminder(chatId, text);
            return;
        }
        if (waitingForEdit.contains(chatId)) {
            updateItem(chatId, text);
            return;
        }
        showMenu(chatId);
    }

    private void addItem(long chatId, String text) throws TelegramApiException, SQLException {
        Category category = selectedCategories.get(chatId);
        if (category == null) {
            updateLastMessage(chatId, "<b>⚠️ Оберіть категорію.</b>", categoryKeyboard());
            return;
        }
        String customCategory = selectedCustomCategories.get(chatId);
        String[] parts = text.split(";", 5);
        if (parts.length < 4) {
            updateLastMessage(chatId, "<b>⚠️ Неправильний формат.</b>\n\n" + itemFormatHint(), cancelKeyboard());
            return;
        }
        try {
            String note = parts.length == 5 ? parts[4].trim() : "Додано через Telegram";
            DraftItem draft = new DraftItem(parts[0].trim(), LocalDate.parse(parts[1].trim()),
                    LocalTime.parse(parts[2].trim()), Integer.parseInt(parts[3].trim()), category, customCategory, note);
            if (draft.date.isAfter(LocalDate.now().plusDays(6))) {
                updateLastMessage(chatId, "<b>⚠️ Неможливо створити запис на цю дату.</b>\n\nВона виходить за межі найближчих 7 днів.", cancelKeyboard());
                return;
            }
            if (draft.date.isBefore(LocalDate.now())) {
                updateLastMessage(chatId, "<b>⚠️ Неможливо створити запис на минулу дату.</b>", cancelKeyboard());
                return;
            }
            if (draft.date.equals(LocalDate.now()) && !draft.time.isAfter(LocalTime.now())) {
                updateLastMessage(chatId, "<b>⚠️ Час початку справи на сьогодні вже минув.</b>", cancelKeyboard());
                return;
            }
            manager.checkNewItem(draft.title, draft.date, draft.time, draft.duration,
                    draft.category, draft.customCategory);
            drafts.put(chatId, draft);
            waitingForItem.remove(chatId);
            waitingForReminder.add(chatId);
            updateLastMessage(chatId, "<b>🔔 Нагадування</b>\n\nЗа скільки хвилин нагадати про справу?\n"
                    + "Введіть число від <b>1</b> до <b>360</b> або пропустіть цей крок.", reminderKeyboard(false));
        } catch (DateTimeParseException | NumberFormatException exception) {
            updateLastMessage(chatId, "<b>⚠️ Неправильний формат.</b>\n\n" + itemFormatHint(), cancelKeyboard());
        } catch (IllegalArgumentException exception) {
            updateLastMessage(chatId, "<b>⚠️ " + escape(exception.getMessage()) + "</b>", cancelKeyboard());
        }
    }

    private void saveReminder(long chatId, String text) throws TelegramApiException, SQLException {
        try {
            int minutes = Integer.parseInt(text.trim());
            if (minutes < 1 || minutes > 360) {
                throw new NumberFormatException();
            }
            saveDraft(chatId, menuMessageIds.get(chatId), minutes);
        } catch (NumberFormatException exception) {
            updateLastMessage(chatId, "<b>⚠️ Введіть число від 1 до 360.</b>", reminderKeyboard(reminderForEdit.contains(chatId)));
        }
    }

    private void updateItem(long chatId, String text) throws TelegramApiException, SQLException {
        Long id = selectedForEdit.get(chatId);
        Category category = selectedCategories.get(chatId);
        if (id == null || category == null) {
            updateLastMessage(chatId, "<b>⚠️ Оберіть справу та категорію.</b>", resultKeyboard());
            return;
        }
        String[] parts = text.split(";", 4);
        if (parts.length < 3) {
            updateLastMessage(chatId, "<b>⚠️ Неправильний формат.</b>\n\n" + itemFormatHint(), cancelKeyboard());
            return;
        }
        try {
            ScheduleItem oldItem = manager.getItemById(id);
            if (oldItem == null) {
                waitingForEdit.remove(chatId);
                selectedForEdit.remove(chatId);
                updateLastMessage(chatId, "<b>⚠️ Запис не знайдено.</b>", resultKeyboard());
                return;
            }
            String note = parts.length == 4 ? parts[3].trim() : oldItem.getNote();
            drafts.put(chatId, new DraftItem(parts[0].trim(), oldItem.getDate(), LocalTime.parse(parts[1].trim()),
                    Integer.parseInt(parts[2].trim()), category, selectedCustomCategories.get(chatId),
                    note, oldItem.getReminderMinutes()));
            DraftItem draft = drafts.get(chatId);
            manager.checkChangedItem(id, draft.title, draft.date, draft.time, draft.duration,
                    draft.category, draft.customCategory);
            waitingForEdit.remove(chatId);
            reminderForEdit.add(chatId);
            String reminder = oldItem.getReminderMinutes() == 0 ? "немає" : oldItem.getReminderMinutes() + " хв.";
            updateLastMessage(chatId, "<b>🔔 Нагадування</b>\n\nПоточне: <b>" + reminder + "</b>\n"
                    + "Введіть нове число від <b>1</b> до <b>360</b>, приберіть або залиште без змін.", reminderKeyboard(true));
        } catch (DateTimeParseException | NumberFormatException exception) {
            updateLastMessage(chatId, "<b>⚠️ Неправильний формат.</b>\n\nНадішліть: <code>Назва; 10:30; 60; Примітка</code>", cancelKeyboard());
        } catch (IllegalArgumentException exception) {
            updateLastMessage(chatId, "<b>⚠️ " + escape(exception.getMessage()) + "</b>", cancelKeyboard());
        } catch (SQLException exception) {
            updateLastMessage(chatId, "<b>⚠️ Не вдалося змінити справу.</b>\n\nПеревірте час, тривалість і перетини.", cancelKeyboard());
        }
    }

    private void saveDraft(long chatId, int messageId, int reminderMinutes) throws TelegramApiException, SQLException {
        DraftItem draft = drafts.get(chatId);
        if (draft == null) {
            clearBotState(chatId);
            showMenu(chatId);
            return;
        }
        boolean edit = reminderForEdit.contains(chatId);
        try {
            if (reminderMinutes > 0 && !LocalDateTime.of(draft.date, draft.time)
                    .minusMinutes(reminderMinutes).isAfter(LocalDateTime.now())) {
                updateLastMessage(chatId, "<b>⚠️ Час нагадування вже минув.</b>\n\nВкажіть менше число або вимкніть нагадування.", reminderKeyboard(edit));
                return;
            }
            ScheduleItem item;
            if (edit) {
                Long id = selectedForEdit.get(chatId);
                if (id == null || !manager.updateItem(id, draft.title, draft.date, draft.time, draft.duration,
                        draft.category, draft.customCategory, draft.note, reminderMinutes)) {
                    clearBotState(chatId);
                    editMessage(chatId, messageId, "<b>⚠️ Запис не знайдено.</b>", resultKeyboard());
                    return;
                }
                item = manager.getItemById(id);
                cancelReminder(chatId, id);
            } else {
                item = manager.addItem(draft.title, draft.date, draft.time, draft.duration,
                        draft.category, draft.customCategory, draft.note, reminderMinutes);
            }
            waitingForReminder.remove(chatId);
            reminderForEdit.remove(chatId);
            drafts.remove(chatId);
            selectedForEdit.remove(chatId);
            selectedCategories.remove(chatId);
            selectedCustomCategories.remove(chatId);
            if (item != null) {
                scheduleReminder(chatId, item);
            }
            String reminder = reminderMinutes == 0 ? "🔕 Без нагадування" : "🔔 Нагадування за " + reminderMinutes + " хв.";
            String result = edit ? "<b>✅ Справу змінено</b>" : "<b>✅ Справу додано</b>";
            editMessage(chatId, messageId, result + "\n\n📅 " + item.getDate().format(DateTimeFormatter.ofPattern("dd.MM"))
                    + "\n" + reminder, resultKeyboard());
        } catch (SQLException | IllegalArgumentException exception) {
            updateLastMessage(chatId, "<b>⚠️ Не вдалося зберегти справу.</b>\n\nПеревірте час, тривалість і перетини.", reminderKeyboard(edit));
        }
    }

    private void addCustomCategory(long chatId, String text) throws TelegramApiException, SQLException {
        String name = text.trim();
        if (name.isBlank()) {
            updateLastMessage(chatId, "<b>⚠️ Введіть назву категорії.</b>", cancelKeyboard());
            return;
        }
        if (name.length() > 50) {
            updateLastMessage(chatId, "<b>⚠️ Назва має містити до 50 символів.</b>", cancelKeyboard());
            return;
        }
        if (!customCategoryDao.add(name)) {
            updateLastMessage(chatId, "<b>⚠️ Така категорія вже існує.</b>\n\nВведіть іншу назву або скасуйте дію.", cancelKeyboard());
            return;
        }
        waitingForCategory.remove(chatId);
        if (categoryForItem.remove(chatId)) {
            selectCategory(chatId, menuMessageIds.get(chatId), Category.CUSTOM, name);
            return;
        }
        updateLastMessage(chatId, "<b>✅ Категорію додано</b>\n\n🏷 " + escape(name), categoryListKeyboard());
    }

    private void showDeleteItems(long chatId, int messageId) throws TelegramApiException, SQLException {
        List<ScheduleItem> items = manager.getItemsForWeek(LocalDate.now());
        if (items.isEmpty()) {
            editMessage(chatId, messageId, "<b>🗑 Видалити справу</b>\n\n<i>На найближчі 7 днів справ немає.</i>", resultKeyboard());
            return;
        }
        editMessage(chatId, messageId, "<b>🗑 Видалити справу</b>\n\nОберіть запис на найближчі 7 днів:", deleteKeyboard(items));
    }

    private void chooseItemForDelete(long chatId, int messageId, long id) throws TelegramApiException, SQLException {
        ScheduleItem item = manager.getItemById(id);
        if (item == null) {
            editMessage(chatId, messageId, "<b>⚠️ Запис не знайдено.</b>", resultKeyboard());
            return;
        }
        selectedForDelete.put(chatId, id);
        String text = "<b>🗑 Видалити справу?</b>\n\n<b>" + item.getDate().format(dateFormat) + " · " + item.getStartTime() + "–"
                + item.getEndTime() + "</b>\n" + escape(item.getTitle())
                + "\n\nЦю дію не можна скасувати.";
        editMessage(chatId, messageId, text, deleteConfirmKeyboard(id));
    }

    private void deleteSelectedItem(long chatId, int messageId, long id) throws TelegramApiException, SQLException {
        Long selectedId = selectedForDelete.remove(chatId);
        if (selectedId == null || selectedId != id || !manager.deleteItem(id)) {
            editMessage(chatId, messageId, "<b>⚠️ Не вдалося видалити запис.</b>", resultKeyboard());
            return;
        }
        cancelReminder(chatId, id);
        editMessage(chatId, messageId, "<b>✅ Справу видалено.</b>", resultKeyboard());
    }

    private void showEditItems(long chatId, int messageId) throws TelegramApiException, SQLException {
        List<ScheduleItem> items = manager.getItemsForWeek(LocalDate.now());
        if (items.isEmpty()) {
            editMessage(chatId, messageId, "<b>✏️ Змінити справу</b>\n\n<i>На найближчі 7 днів справ немає.</i>", resultKeyboard());
            return;
        }
        editMessage(chatId, messageId, "<b>✏️ Змінити справу</b>\n\nОберіть запис на найближчі 7 днів:", editKeyboard(items));
    }

    private void chooseItemForEdit(long chatId, int messageId, long id) throws TelegramApiException, SQLException {
        ScheduleItem item = manager.getItemById(id);
        if (item == null) {
            editMessage(chatId, messageId, "<b>⚠️ Запис не знайдено.</b>", resultKeyboard());
            return;
        }
        selectedForEdit.put(chatId, id);
        waitingForEdit.remove(chatId);
        selectedCategories.remove(chatId);
        selectedCustomCategories.remove(chatId);
        editMessage(chatId, messageId, "<b>✏️ Змінити справу</b>\n\nСпочатку оберіть нову категорію:", categoryKeyboard());
    }

    private String getItemsForDay(LocalDate date) {
        try {
            return formatItems("📅 Справи на сьогодні", manager.getItemsForDate(date));
        } catch (SQLException exception) {
            return "<b>⚠️ Помилка</b>\nНе вдалося прочитати розклад.";
        }
    }

    private String getItemsForWeek() {
        try {
            return formatItems("🗓 Справи на тиждень", manager.getItemsForWeek(LocalDate.now()));
        } catch (SQLException exception) {
            return "<b>⚠️ Помилка</b>\nНе вдалося прочитати розклад.";
        }
    }

    private void searchItems(long chatId, String text) throws TelegramApiException, SQLException {
        String[] parts = text.split(";", 2);
        try {
            LocalDate date = LocalDate.parse(parts[0].trim());
            List<ScheduleItem> items = manager.getItemsForDate(date);
            String title = "🔍 Справи на " + date.format(dateFormat);
            if (parts.length == 2) {
                LocalTime time = LocalTime.parse(parts[1].trim());
                items = items.stream().filter(item -> item.getStartTime().equals(time)).toList();
                title += " · " + time;
            }
            waitingForSearch.remove(chatId);
            updateLastMessage(chatId, formatItems(title, items), resultKeyboard());
        } catch (DateTimeParseException exception) {
            updateLastMessage(chatId, "<b>⚠️ Неправильний формат.</b>\n\nВведіть дату або дату й час:\n"
                    + "<code>2026-12-11</code>\n<code>2026-12-11; 14:30</code>", cancelKeyboard());
        }
    }

    private String getCategories() throws SQLException {
        StringBuilder result = new StringBuilder("<b>🏷 Категорії</b>\n\n")
                .append("• Навчання\n• Робота\n• Спорт\n• Відпочинок\n• Інше");
        List<String> customCategories = customCategoryDao.findAll();
        if (!customCategories.isEmpty()) {
            result.append("\n\n<b>Власні:</b>");
            for (String category : customCategories) {
                result.append("\n• ").append(escape(category));
            }
        }
        return result.toString();
    }

    private String helpText() {
        return "<b>ℹ️ Як користуватися ботом</b>\n\n"
                + "Натисніть <b>Сьогодні</b> або <b>Тиждень</b>, щоб побачити розклад.\n\n"
                + "Для нової справи натисніть <b>Додати справу</b>, оберіть категорію і надішліть:\n"
                + "<code>Назва; 2026-12-15; 10:30; 60; Примітка</code>\n\n"
                + "Примітка - необов'язкова. Дата має бути від сьогодні до наступних 7 днів.\n\n"
                + "У розділі <b>Категорії</b> можна додати власну категорію.\n\n"
                + "Через кнопки можна змінювати, видаляти й шукати справи за датою та часом.\n\n"
                + "Бот не дозволить додати дві справи на один час.";
    }

    private String formatItems(String title, List<ScheduleItem> items) {
        if (items.isEmpty()) {
            return "<b>" + title + "</b>\n\n<i>Поки справ немає.</i>";
        }
        StringBuilder result = new StringBuilder("<b>").append(title).append("</b>\n");
        for (ScheduleItem item : items) {
            result.append("\n<b>")
                    .append(item.getDate().format(dateFormat)).append(" · ")
                    .append(item.getStartTime()).append("–")
                    .append(item.getStartTime().plusMinutes(item.getDurationMinutes())).append("</b>\n")
                    .append(escape(item.getTitle())).append("\n")
                    .append("<i>🏷 ").append(escape(categoryName(item.getCategory(), item.getCustomCategory())))
                    .append("</i>\n");
            if (item.getNote() != null && !item.getNote().isBlank()) {
                result.append("<i>📝 ").append(escape(item.getNote())).append("</i>\n");
            }
        }
        return result.toString().trim();
    }

    private InlineKeyboardMarkup menuKeyboard() {
        InlineKeyboardButton today = button("📅 Сьогодні", "today");
        InlineKeyboardButton week = button("🗓 Тиждень", "week");
        InlineKeyboardButton add = button("➕ Додати справу", "add");
        InlineKeyboardButton edit = button("✏️ Змінити справу", "edit");
        InlineKeyboardButton delete = button("🗑 Видалити справу", "delete");
        InlineKeyboardButton search = button("🔍 Пошук", "search");
        InlineKeyboardButton categories = button("🏷 Категорії", "categories");
        InlineKeyboardButton help = button("ℹ️ Допомога", "help");
        return InlineKeyboardMarkup.builder()
                .keyboardRow(new InlineKeyboardRow(today, week))
                .keyboardRow(new InlineKeyboardRow(add))
                .keyboardRow(new InlineKeyboardRow(edit, delete))
                .keyboardRow(new InlineKeyboardRow(search))
                .keyboardRow(new InlineKeyboardRow(categories, help))
                .build();
    }

    private InlineKeyboardMarkup resultKeyboard() {
        InlineKeyboardButton menu = button("◀️ Меню", "menu");
        return InlineKeyboardMarkup.builder()
                .keyboardRow(new InlineKeyboardRow(menu))
                .build();
    }

    private InlineKeyboardMarkup categoryListKeyboard() {
        InlineKeyboardButton add = button("➕ Нова категорія", "newcategory");
        InlineKeyboardButton menu = button("◀️ Меню", "menu");
        return InlineKeyboardMarkup.builder()
                .keyboardRow(new InlineKeyboardRow(add))
                .keyboardRow(new InlineKeyboardRow(menu))
                .build();
    }


    private InlineKeyboardMarkup deleteKeyboard(List<ScheduleItem> items) {
        List<InlineKeyboardRow> rows = new ArrayList<>();
        for (ScheduleItem item : items) {
            rows.add(new InlineKeyboardRow(button("🗑 " + shortDeleteName(item), "delete:" + item.getId())));
        }
        rows.add(new InlineKeyboardRow(button("◀️ Меню", "menu")));
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    private InlineKeyboardMarkup editKeyboard(List<ScheduleItem> items) {
        List<InlineKeyboardRow> rows = new ArrayList<>();
        for (ScheduleItem item : items) {
            rows.add(new InlineKeyboardRow(button("✏️ " + shortDeleteName(item), "edit:" + item.getId())));
        }
        rows.add(new InlineKeyboardRow(button("◀️ Меню", "menu")));
        return InlineKeyboardMarkup.builder().keyboard(rows).build();
    }

    private InlineKeyboardMarkup deleteConfirmKeyboard(long id) {
        InlineKeyboardButton confirm = button("✅ Так, видалити", "confirmdelete:" + id);
        InlineKeyboardButton cancel = button("❌ Скасувати", "cancel");
        return InlineKeyboardMarkup.builder()
                .keyboardRow(new InlineKeyboardRow(confirm, cancel))
                .build();
    }

    private InlineKeyboardMarkup cancelKeyboard() {
        InlineKeyboardButton cancel = button("❌ Скасувати", "cancel");
        return InlineKeyboardMarkup.builder().keyboardRow(new InlineKeyboardRow(cancel)).build();
    }

    private InlineKeyboardMarkup reminderKeyboard(boolean edit) {
        InlineKeyboardButton cancel = button("❌ Скасувати", "cancel");
        if (!edit) {
            InlineKeyboardButton skip = button("🔕 Без нагадування", "skipreminder");
            return InlineKeyboardMarkup.builder()
                    .keyboardRow(new InlineKeyboardRow(skip))
                    .keyboardRow(new InlineKeyboardRow(cancel))
                    .build();
        }
        InlineKeyboardButton off = button("🔕 Прибрати", "reminderoff");
        InlineKeyboardButton keep = button("↩️ Не змінювати", "reminderkeep");
        return InlineKeyboardMarkup.builder()
                .keyboardRow(new InlineKeyboardRow(off, keep))
                .keyboardRow(new InlineKeyboardRow(cancel))
                .build();
    }

    private InlineKeyboardMarkup categoryKeyboard() throws SQLException {
        InlineKeyboardButton study = button("Навчання", "category:STUDY");
        InlineKeyboardButton work = button("Робота", "category:WORK");
        InlineKeyboardButton sport = button("Спорт", "category:SPORT");
        InlineKeyboardButton rest = button("Відпочинок", "category:REST");
        InlineKeyboardButton other = button("Інше", "category:OTHER");
        InlineKeyboardButton newCategory = button("➕ Нова категорія", "newcategoryitem");
        InlineKeyboardButton cancel = button("❌ Скасувати", "cancel");
        List<InlineKeyboardRow> rows = new ArrayList<>();
        rows.add(new InlineKeyboardRow(study, work));
        rows.add(new InlineKeyboardRow(sport, rest));
        rows.add(new InlineKeyboardRow(other, newCategory));
        rows.add(new InlineKeyboardRow(cancel));
        List<String> customCategories = customCategoryDao.findAll();
        for (int index = 0; index < customCategories.size(); index += 2) {
            InlineKeyboardButton first = button(shortCustomName(customCategories.get(index)), "custom:" + index);
            if (index + 1 < customCategories.size()) {
                InlineKeyboardButton second = button(shortCustomName(customCategories.get(index + 1)), "custom:" + (index + 1));
                rows.add(new InlineKeyboardRow(first, second));
            } else {
                rows.add(new InlineKeyboardRow(first));
            }
        }
        return InlineKeyboardMarkup.builder()
                .keyboard(rows)
                .build();
    }

    private InlineKeyboardButton button(String text, String data) {
        return InlineKeyboardButton.builder().text(text).callbackData(data).build();
    }

    private void clearBotState(long chatId) {
        waitingForItem.remove(chatId);
        waitingForEdit.remove(chatId);
        waitingForCategory.remove(chatId);
        waitingForSearch.remove(chatId);
        waitingForReminder.remove(chatId);
        reminderForEdit.remove(chatId);
        categoryForItem.remove(chatId);
        selectedCategories.remove(chatId);
        selectedCustomCategories.remove(chatId);
        selectedForDelete.remove(chatId);
        selectedForEdit.remove(chatId);
        drafts.remove(chatId);
    }

    public void scheduleUpcomingReminders() {
        try {
            for (ScheduleItem item : manager.getItemsForWeek(LocalDate.now())) {
                for (Long chatId : allowedChatIds) {
                    scheduleReminder(chatId, item);
                }
            }
        } catch (SQLException exception) {
            System.out.println("Не вдалося запланувати нагадування.");
        }
    }

    public void close() {
        reminderExecutor.shutdownNow();
    }

    private void scheduleReminder(long chatId, ScheduleItem item) {
        if (item.getReminderMinutes() < 1) {
            return;
        }
        long delay = Duration.between(LocalDateTime.now(),
                LocalDateTime.of(item.getDate(), item.getStartTime()).minusMinutes(item.getReminderMinutes())).toMillis();
        if (delay <= 0) {
            return;
        }
        String key = chatId + ":" + item.getId();
        cancelReminder(chatId, item.getId());
        ScheduledFuture<?> future = reminderExecutor.schedule(() -> sendReminder(chatId, item), delay, TimeUnit.MILLISECONDS);
        scheduledReminders.put(key, future);
    }

    private void cancelReminder(long chatId, long itemId) {
        ScheduledFuture<?> future = scheduledReminders.remove(chatId + ":" + itemId);
        if (future != null) {
            future.cancel(false);
        }
    }

    private void sendReminder(long chatId, ScheduleItem item) {
        try {
            send(chatId, "<b>🔔 Нагадування</b>\n\n<b>" + item.getStartTime() + "</b> - "
                    + escape(item.getTitle()) + "\n🏷 "
                    + escape(categoryName(item.getCategory(), item.getCustomCategory())), resultKeyboard());
        } catch (TelegramApiException exception) {
            System.out.println("Не вдалося надіслати нагадування.");
        }
    }

    private void showMenu(long chatId) throws TelegramApiException {
        updateLastMessage(chatId, "<b>📌 PlanDay</b>\nВаш особистий розклад.\n\nОберіть дію:", menuKeyboard());
    }

    private void updateLastMessage(long chatId, String text, InlineKeyboardMarkup keyboard) throws TelegramApiException {
        Integer messageId = menuMessageIds.get(chatId);
        if (messageId == null) {
            SendMessage message = SendMessage.builder().chatId(chatId).text(text)
                    .parseMode(ParseMode.HTML).replyMarkup(keyboard).build();
            Message sentMessage = client.execute(message);
            menuMessageIds.put(chatId, sentMessage.getMessageId());
            return;
        }
        editMessage(chatId, messageId, text, keyboard);
    }

    private void editMessage(long chatId, int messageId, String text, InlineKeyboardMarkup keyboard)
            throws TelegramApiException {
        EditMessageText message = EditMessageText.builder()
                .chatId(chatId)
                .messageId(messageId)
                .text(text)
                .parseMode(ParseMode.HTML)
                .replyMarkup(keyboard)
                .build();
        client.execute(message);
    }

    private void send(long chatId, String text, InlineKeyboardMarkup keyboard) throws TelegramApiException {
        SendMessage message = SendMessage.builder().chatId(chatId).text(text)
                .parseMode(ParseMode.HTML).replyMarkup(keyboard).build();
        client.execute(message);
    }

    private void deleteUserMessage(Message message) {
        try {
            client.execute(DeleteMessage.builder()
                    .chatId(message.getChatId())
                    .messageId(message.getMessageId())
                    .build());
        } catch (TelegramApiException exception) {
            System.out.println("Не вдалося видалити повідомлення.");
        }
    }

    private String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void selectCategory(long chatId, int messageId, Category category, String customCategory)
            throws TelegramApiException, SQLException {
        selectedCategories.put(chatId, category);
        selectedCustomCategories.put(chatId, customCategory);
        if (selectedForEdit.containsKey(chatId)) {
            ScheduleItem item = manager.getItemById(selectedForEdit.get(chatId));
            if (item == null) {
                selectedForEdit.remove(chatId);
                editMessage(chatId, messageId, "<b>⚠️ Запис не знайдено.</b>", resultKeyboard());
                return;
            }
            waitingForEdit.add(chatId);
            editMessage(chatId, messageId, editItemHint(category, customCategory, item), cancelKeyboard());
            return;
        }
        waitingForItem.add(chatId);
        editMessage(chatId, messageId, addItemHint(category, customCategory), cancelKeyboard());
    }

    private String addItemHint(Category category, String customCategory) {
        return "<b>🏷 Категорія: " + escape(categoryName(category, customCategory)) + "</b>\n\n" + itemFormatHint();
    }

    private String itemFormatHint() {
        return "Надішліть справу одним повідомленням:\n<code>Назва; 2026-12-15; 10:30; 60; Примітка</code>"
                + "\n\n<b>2026-12-15</b> - дата (від сьогодні до наступних 7 днів)\n"
                + "<b>10:30</b> - час початку\n<b>60</b> - тривалість у хвилинах\n"
                + "<b>Примітка</b> - необов'язкове п'яте поле";
    }

    private String editItemHint(Category category, String customCategory, ScheduleItem item) {
        String note = item.getNote() == null ? "" : item.getNote();
        return "<b>🏷 Категорія: " + escape(categoryName(category, customCategory)) + "</b>\n\n"
                + "Надішліть нові дані одним повідомленням:\n"
                + "<code>Назва; " + item.getStartTime() + "; " + item.getDurationMinutes() + "; Примітка</code>\n\n"
                + "Поточна назва: <b>" + escape(item.getTitle()) + "</b>\n"
                + "Поточна примітка: <i>" + escape(note.isBlank() ? "немає" : note) + "</i>";
    }

    private String categoryName(Category category, String customCategory) {
        if (category == Category.CUSTOM && customCategory != null) {
            return customCategory;
        }
        return category.getDisplayName();
    }

    private String shortCustomName(String name) {
        return name.length() > 18 ? name.substring(0, 17) + "…" : name;
    }

    private String shortDeleteName(ScheduleItem item) {
        String title = item.getTitle();
        if (title.length() > 22) {
            title = title.substring(0, 21) + "…";
        }
        return item.getDate().format(dateFormat) + " · " + item.getStartTime() + " · " + title;
    }

    private static class DraftItem {
        private final String title;
        private final LocalDate date;
        private final LocalTime time;
        private final int duration;
        private final Category category;
        private final String customCategory;
        private final String note;
        private final int reminderMinutes;

        private DraftItem(String title, LocalDate date, LocalTime time, int duration, Category category, String customCategory, String note) {
            this(title, date, time, duration, category, customCategory, note, 0);
        }

        private DraftItem(String title, LocalDate date, LocalTime time, int duration, Category category, String customCategory,
                          String note, int reminderMinutes) {
            this.title = title;
            this.date = date;
            this.time = time;
            this.duration = duration;
            this.category = category;
            this.customCategory = customCategory;
            this.note = note;
            this.reminderMinutes = reminderMinutes;
        }
    }
}
