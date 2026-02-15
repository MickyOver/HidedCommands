package com.hidecommands.paper.model;

import com.hidecommands.core.protocol.CommandNodeView;

import java.util.List;

public record GuiView(MenuType menuType,
                      List<String> backends,
                      List<String> categories,
                      String backend,
                      String category,
                      String parentPath,
                      List<String> groups,
                      List<CommandNodeView> nodes,
                      int page,
                      String searchQuery) {
}
