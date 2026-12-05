package com.toolgate;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
@SpringBootApplication
@EnableScheduling

public class InvocationApplication { public static void main(String[] args) { SpringApplication.run(InvocationApplication.class, args); } }