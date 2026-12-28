# 集合框架与泛型讲义

## 1. ArrayList 与 LinkedList

ArrayList 随机访问是常数时间，LinkedList 头尾插入更省复制但随机访问需要遍历。

## 2. HashMap 冲突

HashMap 通过链地址法处理哈希冲突，同一桶元素过多且容量足够时会树化。

## 3. 泛型擦除

Java 泛型在编译后发生类型擦除，运行时不能直接创建参数化类型数组。

## 4. 比较器

Comparator 只负责比较逻辑，不应修改被比较对象；返回负数表示左边排在前面。

## 5. 迭代删除

遍历 List 时删除元素应使用 Iterator.remove 或 removeIf，直接调用 list.remove 会触发并发修改异常。
