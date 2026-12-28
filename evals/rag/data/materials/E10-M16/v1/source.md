# Java 异常处理与资源关闭讲义

## 1. checked 异常

受检异常必须在方法签名声明或用 try-catch 处理，编译器会强制检查。

## 2. finally 执行

finally 块通常都会执行，用于释放资源；块内 return 会覆盖 try 中的返回值。

## 3. try-with-resources

try-with-resources 在离开语句时按资源声明的逆序自动关闭资源，关闭异常会被抑制。

## 4. 异常包装

捕获底层异常后应保留 cause 再抛出业务异常，禁止用空异常丢失堆栈。

## 5. 自定义异常

自定义业务异常通常继承 RuntimeException，并携带稳定错误码而不直接暴露供应商响应。
