package com.jitsimeet.api.transcript;

import java.util.List;

public record FinalMinutes(String title, String summary, List<String> decisions, List<String> risks,
                           List<Todo> todos) {
    public record Todo(String text, String owner, String dueDate, String priority) { }
}
