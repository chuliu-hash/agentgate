package com.toolgate.controller;
import org.springframework.web.bind.annotation.*;
import java.util.LinkedHashMap;
import java.util.Map;
@RestController @RequestMapping("/mock-api")
public class MockApiController {
 @GetMapping("/weather") public Map<String,Object> weather(@RequestParam(defaultValue="beijing") String city){Map<String,Object> d=new LinkedHashMap<>();d.put("city",city);d.put("weather","sunny");d.put("temperature",26);d.put("humidity",45);d.put("provider","mock-upstream");return d;}
 @GetMapping("/order/{id}") public Map<String,Object> order(@PathVariable String id){Map<String,Object>d=new LinkedHashMap<>();d.put("orderId",id);d.put("status","PAID");d.put("amount",199.00);d.put("phone","13812345678");d.put("email","buyer@example.com");d.put("address","北京市朝阳区某某街道 100 号");return d;}
 @GetMapping("/user/{id}") public Map<String,Object> user(@PathVariable String id){Map<String,Object>d=new LinkedHashMap<>();d.put("userId",id);d.put("name","张三");d.put("mobile","13900001111");d.put("idCard","110101199001011234");d.put("email","zhangsan@example.com");d.put("bankCard","6222020202020202020");d.put("address","上海市浦东新区某某路 88 号");return d;}
}
