package io.github.pavlovus.ir.wildcard;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Set of strings over any alphabet with fast enumeration of keys by prefix. */
public final class Trie {
    private static final class Node {
        private final Map<Character, Node> children = new TreeMap<>();
        private boolean isKey;
    }

    private final Node root = new Node();
    private int size = 0;

    public void add(String key) {
        Node node = root;
        for (int i = 0; i < key.length(); i++) node = node.children.computeIfAbsent(key.charAt(i), c -> new Node());
        if (!node.isKey) size++;
        node.isKey = true;
    }

    public int size() { return size; }

    public boolean contains(String key) {
        Node node = find(key);
        return node != null && node.isKey;
    }

    /** Keys that start with the prefix, in ascending order. */
    public List<String> keysWithPrefix(String prefix) {
        List<String> keys = new ArrayList<>();
        Node node = find(prefix);
        if (node != null) collect(node, new StringBuilder(prefix), keys);
        return keys;
    }

    private Node find(String prefix) {
        Node node = root;
        for (int i = 0; i < prefix.length() && node != null; i++) node = node.children.get(prefix.charAt(i));
        return node;
    }

    private static void collect(Node node, StringBuilder path, List<String> keys) {
        if (node.isKey) keys.add(path.toString());
        for (Map.Entry<Character, Node> child : node.children.entrySet()) {
            path.append(child.getKey());
            collect(child.getValue(), path, keys);
            path.setLength(path.length() - 1);
        }
    }
}
