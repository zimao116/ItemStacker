# ItemStacker 0.1.0-alpha.5

Minecraft Java 26.3 · Fabric

## ภาษาไทย

1. รวมไอเทมได้เร็วขึ้นเมื่อมีของหลายชนิดตกพร้อมกันจำนวนมาก
2. ผู้เล่นและ Hopper ยังเก็บของจากกองอื่นได้ระหว่างที่ไอเทมกำลังรวมกัน

## English

1. Items merge faster when many different items drop at once.
2. Players and hoppers can still collect items from other piles during a merge.

# ItemStacker 0.1.0-alpha.4

Minecraft Java 26.3 · Fabric

## ภาษาไทย

ลดการใช้หน่วยความจำชั่วคราวตอนค้นหาและรวมไอเทม โดยเฉพาะเมื่อมีไอเทมชื่อต่างกันตกอยู่ใกล้กันจำนวนมาก

## English

ItemStacker now allocates less memory while checking which drops can stack, especially when lots of items with different names land close together.

# ItemStacker 0.1.0-alpha.3

Minecraft Java 26.3 · Fabric

## ภาษาไทย

1. ลดการค้นหาไอเทมซ้ำเมื่อมีของตกพร้อมกันจำนวนมาก โดยเฉพาะไอเทมที่ชื่อต่างกัน รวมถึง Shulker Box และ Bundle ที่มีของข้างในต่างกัน
2. ลดโอกาสที่ไอเทมจะซ้ำเมื่อม็อดอื่นเกิดข้อผิดพลาดระหว่างใส่ของเข้ากระเป๋าผู้เล่น

## English

1. Reduced lag when many items drop together, especially items with different names and Shulker Boxes or Bundles with different contents.
2. Reduced the risk of duplicate items when another mod runs into an error while adding items to your inventory.

# ItemStacker 0.1.0-alpha.2

Minecraft Java 26.3 · Fabric

## ภาษาไทย

1. ปรับให้กองไอเทมใช้เวลารอเก็บและเวลาหายไปตามไอเทมที่ตกล่าสุด โดยใช้ค่าของ Minecraft Vanilla
2. แก้ปัญหาผู้เล่นหลายคนเก็บจากกองเดียวกันซ้ำใน Tick เดียวกัน ทุกคนรวมกันเก็บได้สูงสุด 1 Stack ต่อกองต่อ Tick
3. ลดความเสี่ยงที่ไอเทมจะหายหรือซ้ำเมื่อ Hopper เก็บของหรือเมื่อของดรอปจาก Shulker Box และ Bundle ที่ถูกทำลาย

## English

1. Merged piles now use the newest drop’s vanilla pickup delay and remaining lifetime.
2. Fixed multiple players collecting from the same pile in a single tick. Each pile allows one stack per tick across all players.
3. Reduced the risk of item loss or duplication during hopper transfers and when destroyed Shulker Boxes or Bundles drop their contents.
