package com.phonepro.config;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class ApiErrorHandlingTest {
 @RestController static class Demo {
  @GetMapping("/sales") String sales(@RequestParam java.util.UUID storeId) { return "ok"; }
  @PostMapping("/object") String object(@RequestBody java.util.Map<String,Object> body) { return "ok"; }
 }
 @Test void missingOrMalformedInputIs400() throws Exception {
  var mvc=MockMvcBuilders.standaloneSetup(new Demo()).setControllerAdvice(new GlobalExceptionHandler()).build();
  mvc.perform(get("/sales")).andExpect(status().isBadRequest());
  mvc.perform(get("/sales").param("storeId","not-a-uuid")).andExpect(status().isBadRequest());
  mvc.perform(post("/object").contentType("application/json").content("{" )).andExpect(status().isBadRequest());
 }
}
