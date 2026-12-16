package server.core;

import java.util.LinkedHashMap;
import java.util.Map;

public class ProblemInfo {
    public String id;
    public String qCode;
    public int index;
    public String part;
    public String category;
    public String catCode;
    public String protocol;
    public int port;
    public int qNum;
    public String title;
    public String description;
    public String endpoint;

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("qCode", qCode);
        m.put("index", index);
        m.put("part", part);
        m.put("category", category);
        m.put("catCode", catCode);
        m.put("protocol", protocol);
        m.put("port", port);
        m.put("qNum", qNum);
        m.put("title", title);
        m.put("description", description);
        m.put("endpoint", endpoint);
        return m;
    }
}
