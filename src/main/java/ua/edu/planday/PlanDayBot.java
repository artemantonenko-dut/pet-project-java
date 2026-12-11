package ua.edu.planday;

import org.telegram.telegrambots.client.okhttp.OkHttpTelegramClient;
import org.telegram.telegrambots.longpolling.util.LongPollingSingleThreadUpdateConsumer;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.ParseMode;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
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
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class PlanDayBot implements LongPollingSingleThreadUpdateConsumer {
    private final DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern("dd.MM");
    private final TelegramClient client;
    private final ScheduleManager manager;
    private final CustomCategoryDao customCategoryDao;
    private final Set<Long> allowedChatIds;
    private final Set<Long> waitingForItem = new HashSet<>();
    private final Set<Long> waitingForCategory = new HashSet<>();
    private final Set<Long> categoryForItem = new HashSet<>();
    private final Map<Long, Category> selectedCategories = new HashMap<>();
    private final Map<Long, String> selectedCustomCategories = new HashMap<>();
    private final Map<Long, Integer> menuMessageIds = new HashMap<>();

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
                handleMessage(update.getMessage().getChatId(), update.getMessage().getText());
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
        } else if (action.equals("add")) {
            waitingForItem.remove(chatId);
            waitingForCategory.remove(chatId);
            categoryForItem.remove(chatId);
            selectedCategories.remove(chatId);
            selectedCustomCategories.remove(chatId);
            editMessage(chatId, messageId, "<b>➕ Додати справу</b>\n\nСпочатку оберіть категорію:", categoryKeyboard());
        } else if (action.equals("categories")) {
            editMessage(chatId, messageId, getCategories(), categoryListKeyboard());
        } else if (action.equals("newcategory") || action.equals("newcategoryitem")) {
            waitingForItem.remove(chatId);
            selectedCategories.remove(chatId);
            selectedCustomCategories.remove(chatId);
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
            waitingForItem.remove(chatId);
            waitingForCategory.remove(chatId);
            categoryForItem.remove(chatId);
            selectedCategories.remove(chatId);
            selectedCustomCategories.remove(chatId);
            showMenu(chatId);
        } else if (action.equals("cancel")) {
            waitingForItem.remove(chatId);
            waitingForCategory.remove(chatId);
            categoryForItem.remove(chatId);
            selectedCategories.remove(chatId);
            selectedCustomCategories.remove(chatId);
            editMessage(chatId, messageId, "<b>Скасовано.</b>\n\nОберіть наступну дію.", menuKeyboard());
        }
    }

    private void handleMessage(long chatId, String text) throws TelegramApiException, SQLException {
        if (!allowedChatIds.contains(chatId)) {
            send(chatId, "Доступ до бота закрито.", null);
            return;
        }
        if (text.equals("/start")) {
            waitingForItem.remove(chatId);
            waitingForCategory.remove(chatId);
            categoryForItem.remove(chatId);
            selectedCategories.remove(chatId);
            selectedCustomCategories.remove(chatId);
            showMenu(chatId);
            return;
        }
        if (text.equals("/help")) {
            updateLastMessage(chatId, helpText(), resultKeyboard());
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
        showMenu(chatId);
    }

    private void addItem(long chatId, String text) throws TelegramApiException, SQLException {
        Category category = selectedCategories.get(chatId);
        if (category == null) {
            updateLastMessage(chatId, "<b>⚠️ Оберіть категорію.</b>", categoryKeyboard());
            return;
        }
        String customCategory = selectedCustomCategories.get(chatId);
        String[] parts = text.split(";", 3);
        if (parts.length != 3) {
            updateLastMessage(chatId, "<b>⚠️ Неправильний формат.</b>\n\n" + itemFormatHint(), cancelKeyboard());
            return;
        }
        try {
            manager.addItem(parts[0].trim(), LocalDate.now(), LocalTime.parse(parts[1].trim()),
                    Integer.parseInt(parts[2].trim()), category, customCategory, "Додано через Telegram");
            waitingForItem.remove(chatId);
            selectedCategories.remove(chatId);
            selectedCustomCategories.remove(chatId);
            updateLastMessage(chatId, "<b>✅ Справу додано</b>\n\n📅 На сьогодні\n🏷 Категорія: "
                    + escape(categoryName(category, customCategory)), resultKeyboard());
        } catch (SQLException | IllegalArgumentException exception) {
            updateLastMessage(chatId, "<b>⚠️ Не вдалося додати справу.</b>\n\nПеревірте час, тривалість і перетини.", cancelKeyboard());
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
                + "<code>Назва; 10:30; 60</code>\n\n"
                + "<b>10:30</b> - час початку\n<b>60</b> - тривалість у хвилинах\n\n"
                + "У розділі <b>Категорії</b> можна додати власну категорію.\n\n"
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
        InlineKeyboardButton categories = button("🏷 Категорії", "categories");
        InlineKeyboardButton help = button("ℹ️ Допомога", "help");
        return InlineKeyboardMarkup.builder()
                .keyboardRow(new InlineKeyboardRow(today, week))
                .keyboardRow(new InlineKeyboardRow(add))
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

    private InlineKeyboardMarkup cancelKeyboard() {
        InlineKeyboardButton cancel = button("❌ Скасувати", "cancel");
        return InlineKeyboardMarkup.builder().keyboardRow(new InlineKeyboardRow(cancel)).build();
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

    private String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void selectCategory(long chatId, int messageId, Category category, String customCategory)
            throws TelegramApiException {
        selectedCategories.put(chatId, category);
        selectedCustomCategories.put(chatId, customCategory);
        waitingForItem.add(chatId);
        editMessage(chatId, messageId, addItemHint(category, customCategory), cancelKeyboard());
    }

    private String addItemHint(Category category, String customCategory) {
        return "<b>🏷 Категорія: " + escape(categoryName(category, customCategory)) + "</b>\n\n" + itemFormatHint();
    }

    private String itemFormatHint() {
        return "Надішліть справу одним повідомленням:\n<code>Назва; 10:30; 60</code>"
                + "\n\n<b>10:30</b> - час початку\n<b>60</b> - тривалість у хвилинах";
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
}
