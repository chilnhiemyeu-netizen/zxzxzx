# Chess Mod (Fabric, Minecraft 26.3)

## Build
1. Cài JDK 25.
2. Chép `gradlew`, `gradlew.bat` và thư mục `gradle/` từ fabric-example-mod
   (https://github.com/FabricMC/fabric-example-mod, nhánh 26.3) vào thư mục này.
   Hoặc cài Gradle 9.6 rồi chạy `gradle build`.
3. `./gradlew build` (Windows: `gradlew.bat build`).
4. Lấy `build/libs/chessmod-1.1.0.jar` bỏ vào `mods/` cùng Fabric API.

## Lệnh
- /chess            mở menu / bàn cờ
- /chess duel <tên> thách đấu
- /chess accept, /chess deny
- /chess duel <tên> <phút>
- /chess spectate <tên>, /chess bet <tên> <số kim cương>
- /chess top, /chess puzzle

## Lấy .jar mà không cài gì (GitHub Actions)
Tạo repo trên GitHub, tải toàn bộ file trong thư mục này lên (kể cả `.github/workflows/build.yml`),
mở tab Actions, đợi "build" chạy xong rồi tải mục `chessmod-jar`.
