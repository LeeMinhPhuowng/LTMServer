package server.ws;

import com.sun.net.httpserver.*;
import org.w3c.dom.*;
import javax.xml.parsers.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class SoapServerHandler implements HttpHandler {
    private final String serviceName;
    private final WsDataHandler dataHandler;
    private final WsCharHandler charHandler;
    private final WsObjectHandler objectHandler;

    public SoapServerHandler(String serviceName, WsDataHandler dh, WsCharHandler ch, WsObjectHandler oh) {
        this.serviceName = serviceName;
        this.dataHandler = dh;
        this.charHandler = ch;
        this.objectHandler = oh;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String query = exchange.getRequestURI().getQuery();
        if ("GET".equalsIgnoreCase(method) && (query != null && query.toLowerCase().contains("wsdl"))) {
            String host = exchange.getRequestHeaders().getFirst("Host");
            if (host == null || host.isBlank()) host = "localhost:8080";
            String wsdl = buildWsdl(serviceName, "http://" + host + "/JNPWS/" + serviceName);
            byte[] bytes = wsdl.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/xml; charset=UTF-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) { os.write(bytes); }
            return;
        }

        if (!"POST".equalsIgnoreCase(method)) {
            String info = "SOAP Endpoint: " + serviceName + " (append ?wsdl for WSDL)";
            byte[] bytes = info.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) { os.write(bytes); }
            return;
        }

        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String respXml;
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setNamespaceAware(true);
            Document doc = dbf.newDocumentBuilder().parse(new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
            Element root = doc.getDocumentElement();
            if (root == null || !"Envelope".equals(root.getLocalName())) {
                throw new IllegalArgumentException("Invalid SOAP Envelope");
            }
            Element opEl = findSoapOperationElement(doc);
            if (opEl == null) throw new IllegalArgumentException("Empty SOAP Body");

            String opName = opEl.getLocalName();
            String studentCode = getTextParam(opEl, "studentCode", 0);
            String qCode = getTextParam(opEl, "qCode", 1);
            String scErr = server.core.ExamSession.validateStudentCode(studentCode);
            if (scErr != null) {
                server.core.SubmissionStore.record(studentCode, qCode, null, "WS", "ERROR",
                        server.core.StreakTracker.Profile.STANDARD, "", "", opName, 0, scErr);
                throw new IllegalArgumentException(scErr);
            }
            String ipErr = server.core.ExamSession.validateLocalIpForStudent(studentCode, exchange.getLocalAddress().getAddress());
            if (ipErr != null) {
                server.core.SubmissionStore.record(studentCode, qCode, null, "WS", "ERROR",
                        server.core.StreakTracker.Profile.STANDARD, "", "", opName, 0, ipErr);
                throw new IllegalArgumentException(ipErr);
            }
            String innerResp = dispatch(opName, studentCode, qCode, opEl, body);
            respXml = wrapSoapResponse(opName, innerResp);
        } catch (Exception e) {
            respXml = wrapSoapFault(e.getMessage());
        }

        byte[] bytes = respXml.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/xml; charset=UTF-8");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) { os.write(bytes); }
    }

    private String dispatch(String opName, String studentCode, String qCode, Element opEl, String rawXml) {
        if ("DataService".equals(serviceName)) {
            if ("getData".equals(opName) || "getDataDouble".equals(opName)) {
                return dataHandler.handleGetData(studentCode, qCode);
            } else if (opName.startsWith("submitData")) {
                dataHandler.handleSubmitData(studentCode, qCode, extractFlatValues(opEl), extract2DRows(opEl));
                return "";
            }
            throw new IllegalArgumentException("Unknown operation on DataService: " + opName);
        } else if ("CharacterService".equals(serviceName)) {
            if ("requestCharacter".equals(opName) || "requestString".equals(opName) || "requestStringArray".equals(opName)) {
                return charHandler.handleRequest(studentCode, qCode);
            } else if (opName.startsWith("submitCharacter")) {
                charHandler.handleSubmit(studentCode, qCode, extractFlatValues(opEl));
                return "";
            }
            throw new IllegalArgumentException("Unknown operation on CharacterService: " + opName);
        } else if ("ObjectService".equals(serviceName)) {
            if ("requestObject".equals(opName) || "requestListObject".equals(opName)) {
                return objectHandler.handleRequestObject(studentCode, qCode);
            } else if (opName.startsWith("submitObject")) {
                objectHandler.handleSubmitObject(studentCode, qCode, extractAllLeafFields(opEl), extract2DRows(opEl), rawXml);
                return "";
            }
            throw new IllegalArgumentException("Unknown operation on ObjectService: " + opName);
        }
        return "";
    }

    private Element findSoapOperationElement(Document doc) {
        NodeList bodies = doc.getElementsByTagNameNS("*", "Body");
        if (bodies.getLength() == 0) return null;
        NodeList children = bodies.item(0).getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element el) return el;
        }
        return null;
    }

    private String getTextParam(Element opEl, String name, int fallbackIdx) {
        NodeList children = opEl.getChildNodes();
        List<Element> elems = new ArrayList<>();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element el) {
                elems.add(el);
                if (name.equalsIgnoreCase(el.getLocalName())) return el.getTextContent().trim();
            }
        }
        if (fallbackIdx < elems.size()) return elems.get(fallbackIdx).getTextContent().trim();
        return "";
    }

    private List<Element> getPayloadElements(Element opEl) {
        List<Element> res = new ArrayList<>();
        NodeList children = opEl.getChildNodes();
        int idx = 0;
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element el) {
                String ln = el.getLocalName();
                if ("studentCode".equalsIgnoreCase(ln) || "qCode".equalsIgnoreCase(ln) || idx < 2) {
                    idx++;
                    continue;
                }
                res.add(el);
                idx++;
            }
        }
        return res;
    }

    private List<String> extractFlatValues(Element opEl) {
        List<String> vals = new ArrayList<>();
        for (Element el : getPayloadElements(opEl)) collectLeafTexts(el, vals);
        return vals;
    }

    private List<List<String>> extract2DRows(Element opEl) {
        List<List<String>> rows = new ArrayList<>();
        for (Element rowEl : getPayloadElements(opEl)) {
            List<String> row = new ArrayList<>();
            boolean hasChildEl = false;
            NodeList nl = rowEl.getChildNodes();
            for (int i = 0; i < nl.getLength(); i++) {
                if (nl.item(i) instanceof Element child) {
                    hasChildEl = true;
                    row.add(child.getTextContent().trim());
                }
            }
            if (hasChildEl) rows.add(row);
        }
        return rows;
    }

    private void collectLeafTexts(Element el, List<String> out) {
        boolean hasChildEl = false;
        NodeList nl = el.getChildNodes();
        for (int i = 0; i < nl.getLength(); i++) {
            if (nl.item(i) instanceof Element child) { hasChildEl = true; collectLeafTexts(child, out); }
        }
        if (!hasChildEl) out.add(el.getTextContent());
    }

    private Map<String, List<String>> extractAllLeafFields(Element opEl) {
        Map<String, List<String>> map = new LinkedHashMap<>();
        collectLeafFields(opEl, map);
        map.remove("studentCode");
        map.remove("qCode");
        return map;
    }

    private void collectLeafFields(Element el, Map<String, List<String>> map) {
        boolean hasChildEl = false;
        NodeList nl = el.getChildNodes();
        for (int i = 0; i < nl.getLength(); i++) {
            if (nl.item(i) instanceof Element child) { hasChildEl = true; collectLeafFields(child, map); }
        }
        if (!hasChildEl) {
            String k = el.getLocalName();
            if (k != null) map.computeIfAbsent(k, x -> new ArrayList<>()).add(el.getTextContent().trim());
        }
    }

    private String wrapSoapResponse(String opName, String inner) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<S:Envelope xmlns:S=\"http://schemas.xmlsoap.org/soap/envelope/\">"
                + "<S:Body><ns2:" + opName + "Response xmlns:ns2=\"http://medianews.vn/\">"
                + inner
                + "</ns2:" + opName + "Response></S:Body></S:Envelope>";
    }

    private String wrapSoapFault(String msg) {
        String safe = msg == null ? "Internal Error" : msg.replace("&", "&amp;").replace("<", "&lt;");
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<S:Envelope xmlns:S=\"http://schemas.xmlsoap.org/soap/envelope/\">"
                + "<S:Body><S:Fault><faultcode>S:Server</faultcode><faultstring>" + safe + "</faultstring></S:Fault></S:Body></S:Envelope>";
    }

    private String buildWsdl(String svc, String location) {
        String types = "";
        if ("ObjectService".equals(svc)) {
            types = """
              <types>
                <xsd:schema targetNamespace="http://medianews.vn/">
                  <xsd:complexType name="ProductY"><xsd:sequence>
                    <xsd:element name="price" type="xsd:float"/>
                    <xsd:element name="taxRate" type="xsd:float"/>
                    <xsd:element name="discount" type="xsd:float"/>
                    <xsd:element name="finalPrice" type="xsd:float"/>
                  </xsd:sequence></xsd:complexType>
                  <xsd:complexType name="Employee"><xsd:sequence>
                    <xsd:element name="startDate" type="xsd:dateTime"/>
                    <xsd:element name="endDate" type="xsd:dateTime"/>
                    <xsd:element name="workingDays" type="xsd:int"/>
                  </xsd:sequence></xsd:complexType>
                  <xsd:complexType name="EmployeeY"><xsd:sequence>
                    <xsd:element name="name" type="xsd:string"/>
                    <xsd:element name="startDate" type="xsd:dateTime"/>
                  </xsd:sequence></xsd:complexType>
                  <xsd:complexType name="Student"><xsd:sequence>
                    <xsd:element name="name" type="xsd:string"/>
                    <xsd:element name="score" type="xsd:float"/>
                  </xsd:sequence></xsd:complexType>
                  <xsd:complexType name="StudentY"><xsd:sequence>
                    <xsd:element name="studentId" type="xsd:string"/>
                    <xsd:element name="name" type="xsd:string"/>
                    <xsd:element name="subject" type="xsd:string"/>
                    <xsd:element name="score" type="xsd:float"/>
                  </xsd:sequence></xsd:complexType>
                  <xsd:complexType name="Order"><xsd:sequence>
                    <xsd:element name="customerId" type="xsd:string"/>
                    <xsd:element name="amount" type="xsd:float"/>
                    <xsd:element name="status" type="xsd:string"/>
                  </xsd:sequence></xsd:complexType>
                  <xsd:complexType name="OrderY"><xsd:sequence>
                    <xsd:element name="orderId" type="xsd:string"/>
                    <xsd:element name="orderDate" type="xsd:dateTime"/>
                    <xsd:element name="status" type="xsd:string"/>
                    <xsd:element name="customerId" type="xsd:string"/>
                  </xsd:sequence></xsd:complexType>
                  <xsd:complexType name="Project"><xsd:sequence>
                    <xsd:element name="projectId" type="xsd:string"/>
                    <xsd:element name="projectName" type="xsd:string"/>
                    <xsd:element name="completionPercentage" type="xsd:float"/>
                    <xsd:element name="dueDate" type="xsd:dateTime"/>
                  </xsd:sequence></xsd:complexType>
                  <xsd:complexType name="Customer"><xsd:sequence>
                    <xsd:element name="customerId" type="xsd:string"/>
                    <xsd:element name="location" type="xsd:string"/>
                    <xsd:element name="purchaseCount" type="xsd:int"/>
                    <xsd:element name="totalSpent" type="xsd:float"/>
                  </xsd:sequence></xsd:complexType>
                  <xsd:complexType name="CustomerY"><xsd:sequence>
                    <xsd:element name="customerId" type="xsd:string"/>
                    <xsd:element name="lastTransactionDate" type="xsd:dateTime"/>
                  </xsd:sequence></xsd:complexType>
                </xsd:schema>
              </types>
            """;
        }
        String ops = switch (svc) {
            case "DataService" -> """
                <operation name="getData"><input message="tns:req"/><output message="tns:resp"/></operation>
                <operation name="submitData"><input message="tns:submit"/><output message="tns:empty"/></operation>
                """;
            case "CharacterService" -> """
                <operation name="requestCharacter"><input message="tns:req"/><output message="tns:resp"/></operation>
                <operation name="requestString"><input message="tns:req"/><output message="tns:resp"/></operation>
                <operation name="requestStringArray"><input message="tns:req"/><output message="tns:resp"/></operation>
                <operation name="submitCharacter"><input message="tns:submit"/><output message="tns:empty"/></operation>
                """;
            default -> """
                <operation name="requestObject"><input message="tns:req"/><output message="tns:resp"/></operation>
                <operation name="submitObject"><input message="tns:submit"/><output message="tns:empty"/></operation>
                """;
        };
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<definitions xmlns=\"http://schemas.xmlsoap.org/wsdl/\" "
                + "xmlns:soap=\"http://schemas.xmlsoap.org/wsdl/soap/\" "
                + "xmlns:tns=\"http://medianews.vn/\" xmlns:xsd=\"http://www.w3.org/2001/XMLSchema\" "
                + "targetNamespace=\"http://medianews.vn/\" name=\"" + svc + "\">\n"
                + types
                + "  <message name=\"req\"><part name=\"studentCode\" type=\"xsd:string\"/><part name=\"qCode\" type=\"xsd:string\"/></message>\n"
                + "  <message name=\"resp\"><part name=\"return\" type=\"xsd:anyType\"/></message>\n"
                + "  <message name=\"submit\"><part name=\"studentCode\" type=\"xsd:string\"/><part name=\"qCode\" type=\"xsd:string\"/><part name=\"data\" type=\"xsd:anyType\"/></message>\n"
                + "  <message name=\"empty\"/>\n"
                + "  <portType name=\"" + svc + "\">\n" + ops + "  </portType>\n"
                + "  <binding name=\"" + svc + "PortBinding\" type=\"tns:" + svc + "\">\n"
                + "    <soap:binding transport=\"http://schemas.xmlsoap.org/soap/http\" style=\"document\"/>\n"
                + "  </binding>\n"
                + "  <service name=\"" + svc + "\">\n"
                + "    <port name=\"" + svc + "Port\" binding=\"tns:" + svc + "PortBinding\">\n"
                + "      <soap:address location=\"" + location + "\"/>\n"
                + "    </port>\n"
                + "  </service>\n"
                + "</definitions>\n";
    }
}
