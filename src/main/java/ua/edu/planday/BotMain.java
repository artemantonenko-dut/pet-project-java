package ua.edu.planday;

import java.sql.Connection;

public class BotMain {
    public static void main(String[] args) {
        try (Connection connection = DatabaseConnection.getConnection();
             BotRunner bot = new BotRunner()) {
            ScheduleManager manager = new ScheduleManager(new ScheduleItemDao(connection));
            CustomCategoryDao customCategoryDao = new CustomCategoryDao(connection);
            customCategoryDao.prepareTable();
            if (!bot.start(manager, customCategoryDao)) {
                System.out.println("Вкажіть PLANDAY_BOT_TOKEN і PLANDAY_ALLOWED_CHAT_IDS у файлі .env.");
                return;
            }
            Thread.currentThread().join();
        } catch (Exception exception) {
            System.out.println("Не вдалося запустити бота: " + exception.getMessage());
        }
    }
}
