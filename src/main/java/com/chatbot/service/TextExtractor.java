package com.chatbot.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Service
public class TextExtractor {

    public String extractText(MultipartFile file) throws IOException {
        String filename = file.getOriginalFilename();
        if (filename == null) filename = "";

        String lower = filename.toLowerCase();

        if (lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".json")
                || lower.endsWith(".csv") || lower.endsWith(".xml")
                || lower.endsWith(".yaml") || lower.endsWith(".yml")) {
            return new String(file.getBytes(), StandardCharsets.UTF_8);
        }

        if (lower.endsWith(".docx")) {
            return extractDocx(file);
        }

        if (lower.endsWith(".doc")) {
            return extractDoc(file);
        }

        if (lower.endsWith(".pdf")) {
            return extractPdf(file);
        }

        throw new IllegalArgumentException("Unsupported file format: " + filename
                + ". Supported: .txt, .md, .json, .csv, .xml, .yaml, .yml, .docx, .doc, .pdf");
    }

    private String extractDocx(MultipartFile file) throws IOException {
        try (var doc = new XWPFDocument(file.getInputStream());
             var extractor = new XWPFWordExtractor(doc)) {
            return extractor.getText();
        }
    }

    private String extractDoc(MultipartFile file) throws IOException {
        try (var doc = new HWPFDocument(file.getInputStream());
             var extractor = new WordExtractor(doc)) {
            return extractor.getText();
        }
    }

    private String extractPdf(MultipartFile file) throws IOException {
        try (var doc = Loader.loadPDF(file.getBytes())) {
            var stripper = new PDFTextStripper();
            return stripper.getText(doc);
        }
    }
}
