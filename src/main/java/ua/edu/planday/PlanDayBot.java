package ua.edu.planday;

import org.telegram.telegrambots.client.okhttp.OkHttpTelegramClient;
import org.telegram.telegrambots.longpolling.util.LongPollingSingleThreadUpdateConsumer;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class PlanDayBot implements LongPollingSingleThreadUpdateConsumer {
    private final TelegramClient client;
    private final ScheduleManager manager;
    private final Set<Long> allowedChatIds;
    private final Map<Long, Boolean> waitingForItem = new HashMap<>();
    private final Map<Long, Integer> menuMessageIds = new HashMap<>();

    public PlanDayBot(String token, ScheduleManager manager, Set<Long> allowedChatIds) {
        client = new OkHttpTelegramClient(token);
        this.manager = manager;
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
        } catch (TelegramApiException exception) {
            System.out.println("Помилка Telegram: " + exception.getMessage());
        }
    }

    private void handleButton(Update update) throws TelegramApiException {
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
            editMenu(chatId, messageId, getItemsForDay(LocalDate.now()));
        } else if (action.equals("week")) {
            editMenu(chatId, messageId, getItemsForWeek());
        } else if (action.equals("add")) {
            waitingForItem.put(chatId, true);
            editMenu(chatId, messageId, "Напишіть справу так:\nНазва; 10:30; 60\n\nКатегорія буде «Інше».");
        } else if (action.equals("menu")) {
            waitingForItem.remove(chatId);
            editMenu(chatId, messageId, "PlanDay - виберіть дію.");
        }
    }

    private void handleMessage(long chatId, String text) throws TelegramApiException {
        if (!allowedChatIds.contains(chatId)) {
            send(chatId, "Доступ до бота закрито.", null);
            return;
        }
        if (waitingForItem.containsKey(chatId)) {
            addItem(chatId, text);
            return;
        }
        showMenu(chatId, "PlanDay - виберіть дію.");
    }

    private void addItem(long chatId, String text) throws TelegramApiException {
        String[] parts = text.split(";", 3);
        if (parts.length != 3) {
            showMenu(chatId, "Формат: Назва; 10:30; 60");
            return;
        }
        try {
            manager.addItem(parts[0].trim(), LocalDate.now(), LocalTime.parse(parts[1].trim()),
                    Integer.parseInt(parts[2].trim()), Category.OTHER, "Додано через Telegram");
            waitingForItem.remove(chatId);
            showMenu(chatId, "Справу додано на сьогодні.");
        } catch (SQLException | IllegalArgumentException exception) {
            showMenu(chatId, "Не вдалося додати справу. Перевірте формат.");
        }
    }

    private String getItemsForDay(LocalDate date) {
        try {
            return formatItems("Справи на сьогодні", manager.getItemsForDate(date));
        } catch (SQLException exception) {
            return "Не вдалося прочитати розклад.";
        }
    }

    private String getItemsForWeek() {
        try {
            return formatItems("Справи на тиждень", manager.getItemsForWeek(LocalDate.now()));
        } catch (SQLException exception) {
            return "Не вдалося прочитати розклад.";
        }
    }

    private String formatItems(String title, List<ScheduleItem> items) {
        if (items.isEmpty()) {
            return title + ": поки справ немає.";
        }
        StringBuilder result = new StringBuilder(title).append(":\n");
        for (ScheduleItem item : items) {
            result.append(item.getDate()).append(" ")
                    .append(item.getStartTime()).append(" - ")
                    .append(item.getTitle()).append("\n");
        }
        return result.toString();
    }

    private InlineKeyboardMarkup keyboard() {
        InlineKeyboardButton today = button("Справи сьогодні", "today");
        InlineKeyboardButton week = button("На тиждень", "week");
        InlineKeyboardButton add = button("Додати справу", "add");
        InlineKeyboardButton menu = button("Меню", "menu");
        return InlineKeyboardMarkup.builder()
                .keyboardRow(new InlineKeyboardRow(today, week))
                .keyboardRow(new InlineKeyboardRow(add, menu))
                .build();
    }

    private InlineKeyboardButton button(String text, String data) {
        return InlineKeyboardButton.builder().text(text).callbackData(data).build();
    }

    private void showMenu(long chatId, String text) throws TelegramApiException {
        Integer messageId = menuMessageIds.get(chatId);
        if (messageId == null) {
            SendMessage message = SendMessage.builder().chatId(chatId).text(text).replyMarkup(keyboard()).build();
            Message sentMessage = client.execute(message);
            menuMessageIds.put(chatId, sentMessage.getMessageId());
        } else {
            editMenu(chatId, messageId, text);
        }
    }

    private void editMenu(long chatId, int messageId, String text) throws TelegramApiException {
        EditMessageText message = EditMessageText.builder()
                .chatId(chatId)
                .messageId(messageId)
                .text(text)
                .replyMarkup(keyboard())
                .build();
        client.execute(message);
    }

    private void send(long chatId, String text, InlineKeyboardMarkup keyboard) throws TelegramApiException {
        SendMessage message = SendMessage.builder().chatId(chatId).text(text).replyMarkup(keyboard).build();
        client.execute(message);
    }
}
