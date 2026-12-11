package ua.edu.planday;

import org.telegram.telegrambots.longpolling.TelegramBotsLongPollingApplication;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public class BotRunner implements AutoCloseable {
    private TelegramBotsLongPollingApplication application;
    private PlanDayBot bot;

    public boolean start(ScheduleManager manager, CustomCategoryDao customCategoryDao) {
        String token = AppSettings.get("PLANDAY_BOT_TOKEN", "");
        Set<Long> allowedChatIds = readAllowedChatIds();
        if (token.isBlank() || allowedChatIds.isEmpty()) {
            return false;
        }
        try {
            application = new TelegramBotsLongPollingApplication();
            bot = new PlanDayBot(token, manager, customCategoryDao, allowedChatIds);
            application.registerBot(token, bot);
            bot.scheduleUpcomingReminders();
            System.out.println("PlanDay bot запущено.");
            return true;
        } catch (TelegramApiException exception) {
            System.out.println("Не вдалося запустити бота: " + exception.getMessage());
            return false;
        }
    }

    @Override
    public void close() {
        if (application != null) {
            try {
                application.close();
            } catch (Exception exception) {
                System.out.println("Не вдалося зупинити бота.");
            }
        }
        if (bot != null) {
            bot.close();
        }
    }

    private Set<Long> readAllowedChatIds() {
        Set<Long> ids = new HashSet<>();
        String value = AppSettings.get("PLANDAY_ALLOWED_CHAT_IDS", "");
        for (String part : Arrays.asList(value.split(","))) {
            try {
                ids.add(Long.parseLong(part.trim()));
            } catch (NumberFormatException exception) {
                if (!part.isBlank()) {
                    System.out.println("Неправильний chat id: " + part);
                }
            }
        }
        return ids;
    }
}
